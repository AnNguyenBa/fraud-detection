import { Component, inject, signal } from '@angular/core';
import {
  FormArray,
  FormControl,
  FormGroup,
  ReactiveFormsModule,
  Validators
} from '@angular/forms';
import { Router } from '@angular/router';
import { finalize } from 'rxjs';
import { ScoringService } from '../../core/scoring.service';
import { ScoringResultStore } from '../../core/scoring-result.store';
import { ScoreRequest, ScoringTransaction } from '../../core/api.models';
import { httpErrorMessage } from '../../core/http-error-message';

type TransactionForm = FormGroup<Record<string, FormControl<number | null>>>;

@Component({
  selector: 'app-scoring-page',
  standalone: true,
  imports: [ReactiveFormsModule],
  templateUrl: './scoring-page.component.html',
  styleUrl: './scoring-page.component.scss'
})
export class ScoringPageComponent {
  private readonly scoring = inject(ScoringService);
  private readonly resultStore = inject(ScoringResultStore);
  private readonly router = inject(Router);

  readonly featureKeys = Array.from({ length: 28 }, (_, index) => `v${index + 1}`);
  readonly transactions = new FormArray<TransactionForm>([this.createTransaction()]);
  readonly form = new FormGroup({ transactions: this.transactions });
  readonly loading = signal(false);
  readonly errorMessage = signal('');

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
  }

  submit(): void {
    this.errorMessage.set('');
    if (this.form.invalid) {
      this.form.markAllAsTouched();
      this.errorMessage.set('Vui lòng nhập đầy đủ thông tin cho từng giao dịch.');
      return;
    }

    let request: ScoreRequest;
    try {
      request = {
        transactions: this.transactions.controls.map((group) =>
          this.toTransaction(group.getRawValue())
        )
      };
    } catch (error: unknown) {
      this.errorMessage.set(
        error instanceof Error ? error.message : 'Giá trị giao dịch phải là số hữu hạn.'
      );
      return;
    }

    this.loading.set(true);
    this.scoring
      .score(request)
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: (response) => {
          if (
            response.status !== 'SUCCESS' ||
            !Array.isArray(response.results) ||
            response.total !== request.transactions.length ||
            response.results.length !== request.transactions.length
          ) {
            this.errorMessage.set('Máy chủ trả về kết quả chấm điểm không đầy đủ hoặc không thành công.');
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

  private createTransaction(): TransactionForm {
    const controls: Record<string, FormControl<number | null>> = {
      time: new FormControl<number | null>(null, {
        validators: [Validators.required, Validators.min(0)]
      }),
      amount: new FormControl<number | null>(null, {
        validators: [Validators.required, Validators.min(0)]
      })
    };

    for (const feature of this.featureKeys) {
      controls[feature] = new FormControl<number | null>(null, {
        validators: [Validators.required]
      });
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
          ? 'Thời gian giao dịch'
          : field === 'amount'
            ? 'Số tiền giao dịch'
            : field.toUpperCase();
      throw new Error(`${fieldLabel} phải là số hữu hạn.`);
    }
    return value;
  }
}
