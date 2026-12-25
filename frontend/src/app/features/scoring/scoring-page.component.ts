import { Component, computed, inject, signal } from '@angular/core';
import {
  FormArray,
  FormControl,
  FormGroup,
  FormsModule,
  ReactiveFormsModule,
  Validators
} from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import { ScoreRequest, ScoringTransaction } from '../../core/api.models';
import {
  formatDateTime,
  formatNumber,
  predictionLabel,
  riskBadgeClass,
  riskLabel
} from '../../core/formatters';
import { httpErrorMessage } from '../../core/http-error-message';
import { LiveStreamService, StreamScenario } from '../../core/live-stream.service';
import { ScoringResultStore } from '../../core/scoring-result.store';
import { ScoringService } from '../../core/scoring.service';
import {
  MAX_BATCH_TRANSACTIONS,
  downloadSampleScoringCsv,
  parseTransactionFile
} from '../../core/transaction-file-parser';

type TransactionForm = FormGroup<Record<string, FormControl<number | null>>>;

interface FeatureGroupDef {
  title: string;
  keys: string[];
}

@Component({
  selector: 'app-scoring-page',
  standalone: true,
  imports: [FormsModule, ReactiveFormsModule, RouterLink],
  templateUrl: './scoring-page.component.html',
  styleUrl: './scoring-page.component.scss'
})
export class ScoringPageComponent {
  private readonly scoring = inject(ScoringService);
  private readonly resultStore = inject(ScoringResultStore);
  private readonly router = inject(Router);
  readonly liveStream = inject(LiveStreamService);

  readonly formatDateTime = formatDateTime;
  readonly formatNumber = formatNumber;
  readonly riskLabel = riskLabel;
  readonly riskBadgeClass = riskBadgeClass;
  readonly predictionLabel = predictionLabel;

  readonly featureKeys = Array.from({ length: 28 }, (_, index) => `v${index + 1}`);
  readonly featureGroups: FeatureGroupDef[] = [
    { title: 'Nhóm V1 – V7', keys: this.featureKeys.slice(0, 7) },
    { title: 'Nhóm V8 – V14', keys: this.featureKeys.slice(7, 14) },
    { title: 'Nhóm V15 – V21', keys: this.featureKeys.slice(14, 21) },
    { title: 'Nhóm V22 – V28', keys: this.featureKeys.slice(21, 28) }
  ];

  readonly transactions = new FormArray<TransactionForm>([this.createTransaction()]);
  readonly form = new FormGroup({ transactions: this.transactions });
  readonly loading = signal(false);
  readonly statusMessage = signal('');
  readonly errorMessage = signal('');
  readonly uploadDragging = signal(false);
  readonly uploadSuccess = signal('');
  readonly uploadError = signal('');
  readonly uploadFileName = signal('');
  readonly uploadedBatch = signal<{ fileName: string; transactions: ScoringTransaction[] } | null>(null);
  readonly uploadPage = signal(0);
  readonly uploadPageSize = signal(20);

  readonly uploadTotalPages = computed(() => {
    const total = this.uploadedBatch()?.transactions.length ?? 0;
    return Math.max(1, Math.ceil(total / this.uploadPageSize()));
  });

  readonly pagedUploadedRows = computed(() => {
    const batch = this.uploadedBatch();
    if (!batch) {
      return [];
    }
    const start = this.uploadPage() * this.uploadPageSize();
    return batch.transactions.slice(start, start + this.uploadPageSize()).map((row, idx) => ({
      row,
      rowNumber: start + idx + 1
    }));
  });

  readonly uploadRangeStart = computed(() => {
    const total = this.uploadedBatch()?.transactions.length ?? 0;
    return total === 0 ? 0 : this.uploadPage() * this.uploadPageSize() + 1;
  });

  readonly uploadRangeEnd = computed(() => {
    const total = this.uploadedBatch()?.transactions.length ?? 0;
    return Math.min(total, (this.uploadPage() + 1) * this.uploadPageSize());
  });

  addTransaction(): void {
    if (this.transactions.length < 1000) {
      this.transactions.push(this.createTransaction());
    }
  }

  removeTransaction(index: number): void {
    if (this.transactions.length > 1) {
      this.transactions.removeAt(index);
    }
  }

  fillSampleDefaults(index: number): void {
    const group = this.transactions.at(index);
    if (!group) {
      return;
    }
    const patch: Record<string, number> = {
      time: 150000,
      amount: 100
    };
    for (const feature of this.featureKeys) {
      patch[feature] = 0.1;
    }
    group.patchValue(patch);
    group.markAsDirty();
  }

  filledFeatureCount(index: number): number {
    const group = this.transactions.at(index);
    if (!group) {
      return 0;
    }
    return this.featureKeys.filter((k) => {
      const v = group.controls[k]?.value;
      return typeof v === 'number' && Number.isFinite(v);
    }).length;
  }

  hasFieldError(group: TransactionForm, controlName: string): boolean {
    const control = group.controls[controlName];
    return Boolean(control && control.touched && control.invalid);
  }

  toggleStream(): void {
    if (this.liveStream.running()) {
      this.liveStream.stop();
    } else {
      this.liveStream.start();
    }
  }

  onScenarioChange(scenario: StreamScenario): void {
    this.liveStream.setScenario(scenario);
  }

  onIntervalChange(value: number): void {
    this.liveStream.setIntervalMs(Number(value));
  }

  downloadSampleCsv(): void {
    downloadSampleScoringCsv();
  }

  onFileSelected(event: Event): void {
    const input = event.target as HTMLInputElement | null;
    const file = input?.files?.[0];
    if (file) {
      void this.applyUploadedFile(file);
    }
    if (input) {
      input.value = '';
    }
  }

  onDragOver(event: DragEvent): void {
    event.preventDefault();
    this.uploadDragging.set(true);
  }

  onDragLeave(event: DragEvent): void {
    event.preventDefault();
    this.uploadDragging.set(false);
  }

  onDrop(event: DragEvent): void {
    event.preventDefault();
    this.uploadDragging.set(false);
    const file = event.dataTransfer?.files?.[0];
    if (file) {
      void this.applyUploadedFile(file);
    }
  }

  clearUploadedBatch(): void {
    this.uploadedBatch.set(null);
    this.uploadPage.set(0);
    this.uploadSuccess.set('');
    this.uploadError.set('');
    this.uploadFileName.set('');
  }

  goToUploadPage(targetPage: number): void {
    if (targetPage >= 0 && targetPage < this.uploadTotalPages()) {
      this.uploadPage.set(targetPage);
    }
  }

  onUploadPageSizeChange(size: number): void {
    this.uploadPageSize.set(Number(size));
    this.uploadPage.set(0);
  }

  submitUploadedBatch(): void {
    const batch = this.uploadedBatch();
    if (!batch || batch.transactions.length === 0) {
      return;
    }
    this.sendScoringRequest(batch.transactions);
  }

  private async applyUploadedFile(file: File): Promise<void> {
    this.uploadError.set('');
    this.uploadSuccess.set('');
    this.errorMessage.set('');

    if (file.size > 5 * 1024 * 1024) {
      this.uploadError.set('Tệp vượt quá dung lượng tối đa 5 MB.');
      return;
    }

    try {
      const content = await file.text();
      const parsed = parseTransactionFile(file.name, content);
      this.uploadedBatch.set({
        fileName: file.name,
        transactions: parsed.transactions
      });
      this.uploadPage.set(0);
      this.uploadFileName.set(file.name);
      this.uploadSuccess.set(
        `Đã đọc xong ${parsed.transactions.length} giao dịch từ tệp "${file.name}". Nhấn "Kiểm tra ngay (${parsed.transactions.length} giao dịch)" để xử lý.`
      );
    } catch (error: unknown) {
      this.uploadError.set(
        error instanceof Error ? error.message : 'Không thể đọc dữ liệu từ tệp đã chọn.'
      );
    }
  }

  submit(): void {
    this.errorMessage.set('');
    this.statusMessage.set('');
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.errorMessage.set(
        'Dữ liệu chưa hợp lệ: Vui lòng nhập đầy đủ mốc thời gian (≥ 0), số tiền (≥ 0) và đủ 28 chỉ số V1–V28.'
      );
      return;
    }

    let transactions: ScoringTransaction[];
    try {
      transactions = this.transactions.controls.map((group) =>
        this.toTransaction(group.getRawValue())
      );
    } catch (error: unknown) {
      this.errorMessage.set(
        error instanceof Error ? error.message : 'Giá trị giao dịch phải là số hữu hạn.'
      );
      return;
    }

    this.sendScoringRequest(transactions);
  }

  private sendScoringRequest(transactions: ScoringTransaction[]): void {
    const request: ScoreRequest = { transactions };
    this.errorMessage.set('');
    this.loading.set(true);
    this.statusMessage.set(
      `Đang gửi ${request.transactions.length} giao dịch vào hệ thống kiểm tra rủi ro…`
    );

    this.scoring
      .score(request)
      .pipe(
        finalize(() => {
          this.loading.set(false);
          this.statusMessage.set('');
        })
      )
      .subscribe({
        next: (response) => {
          if (
            response.status !== 'SUCCESS' ||
            !Array.isArray(response.results) ||
            response.total !== request.transactions.length ||
            response.results.length !== request.transactions.length
          ) {
            this.errorMessage.set('Máy chủ trả về kết quả đánh giá không đầy đủ hoặc không thành công.');
            return;
          }

          this.resultStore.setResults(
            response.results.map((result, index) => ({
              input: request.transactions[index],
              result
            }))
          );
          void this.router.navigate(['/results']);
        },
        error: (error: unknown) => this.errorMessage.set(httpErrorMessage(error))
      });
  }

  private createTransaction(initial?: ScoringTransaction): TransactionForm {
    const controls: Record<string, FormControl<number | null>> = {
      time: new FormControl<number | null>(initial ? initial.time : null, {
        validators: [Validators.required, Validators.min(0)]
      }),
      amount: new FormControl<number | null>(initial ? initial.amount : null, {
        validators: [Validators.required, Validators.min(0)]
      })
    };

    for (const feature of this.featureKeys) {
      controls[feature] = new FormControl<number | null>(
        initial && typeof initial[feature] === 'number' ? initial[feature] : null,
        {
          validators: [Validators.required]
        }
      );
    }

    return new FormGroup(controls);
  }

  private toTransaction(values: Record<string, number | null>): ScoringTransaction {
    const transaction: ScoringTransaction = {
      time: this.requireFinite(values['time'], 'time'),
      amount: this.requireFinite(values['amount'], 'amount')
    };

    for (const feature of this.featureKeys) {
      transaction[feature] = this.requireFinite(values[feature], feature);
    }

    return transaction;
  }

  private requireFinite(value: number | null | undefined, field: string): number {
    if (typeof value !== 'number' || !Number.isFinite(value)) {
      const fieldLabel =
        field === 'time'
          ? 'Thời gian giao dịch (Time)'
          : field === 'amount'
            ? 'Số tiền giao dịch (Amount)'
            : field.toUpperCase();
      throw new Error(`${fieldLabel} phải là số hữu hạn.`);
    }
    return value;
  }
}
