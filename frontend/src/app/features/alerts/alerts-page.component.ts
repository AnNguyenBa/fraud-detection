import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { Subscription, finalize } from 'rxjs';
import { AlertService } from '../../core/alert.service';
import {
  AlertDetail,
  AlertStatus,
  AlertSummary,
  PagedResponse,
  ReviewVerdict
} from '../../core/api.models';
import { AuthService } from '../../core/auth.service';
import { csvTimestampSuffix, downloadCsvFile } from '../../core/csv-export';
import {
  alertStatusBadgeClass,
  alertStatusLabel,
  formatDateTime,
  formatInteger,
  formatNumber,
  predictionLabel,
  riskBadgeClass,
  riskLabel,
  verdictLabel
} from '../../core/formatters';
import { httpErrorMessage } from '../../core/http-error-message';

@Component({
  selector: 'app-alerts-page',
  standalone: true,
  imports: [FormsModule, RouterLink],
  templateUrl: './alerts-page.component.html',
  styleUrl: './alerts-page.component.scss'
})
export class AlertsPageComponent implements OnInit, OnDestroy {
  private readonly alertService = inject(AlertService);
  private readonly auth = inject(AuthService);
  private sessionSub?: Subscription;

  readonly loading = signal(false);
  readonly exporting = signal(false);
  readonly detailLoading = signal(false);
  readonly saving = signal(false);
  readonly isChecker = signal(false);
  readonly errorMessage = signal('');
  readonly detailError = signal('');
  readonly statusMessage = signal('');

  readonly pageData = signal<PagedResponse<AlertSummary>>({
    items: [],
    page: 0,
    size: 15,
    totalElements: 0,
    totalPages: 0
  });
  readonly selectedDetail = signal<AlertDetail | null>(null);

  search = '';
  statusFilter = '';
  riskFilter = '';
  page = 0;
  readonly pageSize = 15;

  reviewVerdict: ReviewVerdict = 'GIAN_LAN';
  reviewNextStatus: AlertStatus = 'DANG_XEM';
  reviewNote = '';

  readonly formatNumber = formatNumber;
  readonly formatInteger = formatInteger;
  readonly formatDateTime = formatDateTime;
  readonly riskLabel = riskLabel;
  readonly riskBadgeClass = riskBadgeClass;
  readonly alertStatusLabel = alertStatusLabel;
  readonly alertStatusBadgeClass = alertStatusBadgeClass;
  readonly verdictLabel = verdictLabel;
  readonly predictionLabel = predictionLabel;

  ngOnInit(): void {
    this.sessionSub = this.auth.currentUser$.subscribe((session) => {
      const checker =
        session?.roles.some((r) => r.replace(/^ROLE_/, '') === 'CHECKER') ?? false;
      this.isChecker.set(checker);
    });
    this.loadAlerts();
  }

  ngOnDestroy(): void {
    this.sessionSub?.unsubscribe();
  }

  applyFilters(): void {
    this.page = 0;
    this.loadAlerts();
  }

  resetFilters(): void {
    this.search = '';
    this.statusFilter = '';
    this.riskFilter = '';
    this.page = 0;
    this.loadAlerts();
  }

  goToPage(targetPage: number): void {
    if (targetPage < 0 || targetPage >= this.pageData().totalPages) {
      return;
    }
    this.page = targetPage;
    this.loadAlerts();
  }

  loadAlerts(): void {
    this.loading.set(true);
    this.errorMessage.set('');

    this.alertService
      .list({
        page: this.page,
        size: this.pageSize,
        status: this.statusFilter || undefined,
        riskLevel: this.riskFilter || undefined,
        search: this.search || undefined
      })
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: (response) => this.pageData.set(response),
        error: (error: unknown) => this.errorMessage.set(httpErrorMessage(error))
      });
  }

  exportCsv(): void {
    this.exporting.set(true);
    this.errorMessage.set('');

    this.alertService
      .list({
        page: 0,
        size: 100,
        status: this.statusFilter || undefined,
        riskLevel: this.riskFilter || undefined,
        search: this.search || undefined
      })
      .pipe(finalize(() => this.exporting.set(false)))
      .subscribe({
        next: (response) => {
          const headers = [
            'Alert ID',
            'Transaction ID',
            'Amount',
            'Time (s)',
            'Fraud Probability (%)',
            'Anomaly Score',
            'Final Score',
            'Risk Level',
            'Prediction',
            'Model Version',
            'Alert Status',
            'Created At',
            'Latest Verdict',
            'Reviewer',
            'Reviewed At'
          ];
          const rows = (response.items ?? []).map((item) => [
            item.id,
            item.txnId,
            item.txnAmount,
            item.txnTimeSec,
            item.fraudProbability,
            item.anomalyScore,
            item.finalScore,
            this.riskLabel(item.riskLevel),
            item.prediction,
            item.modelVersion ?? '',
            this.alertStatusLabel(item.status),
            item.createdAt,
            item.latestReview ? this.verdictLabel(item.latestReview.verdict) : 'Chưa rà soát',
            item.latestReview?.reviewerUsername ?? '',
            item.latestReview?.reviewedAt ?? ''
          ]);
          downloadCsvFile(`canh-bao-${csvTimestampSuffix()}.csv`, headers, rows);
        },
        error: (error: unknown) => this.errorMessage.set(httpErrorMessage(error))
      });
  }

  openDetail(id: number, preserveStatusMessage = false): void {
    this.detailLoading.set(true);
    this.detailError.set('');
    if (!preserveStatusMessage) {
      this.statusMessage.set('');
    }
    this.alertService
      .getById(id)
      .pipe(finalize(() => this.detailLoading.set(false)))
      .subscribe({
        next: (detail) => {
          this.selectedDetail.set(detail);
          this.syncReviewNextStatusDefault(detail);
        },
        error: (error: unknown) => this.detailError.set(httpErrorMessage(error))
      });
  }

  closeDetail(): void {
    this.selectedDetail.set(null);
    this.detailError.set('');
    this.statusMessage.set('');
  }

  onReviewVerdictChange(): void {
    if (this.reviewVerdict === 'CAN_XEM_THEM') {
      this.reviewNextStatus = 'DANG_XEM';
    }
  }

  changeStatus(id: number, status: AlertStatus): void {
    this.saving.set(true);
    this.detailError.set('');
    this.statusMessage.set('');
    this.alertService
      .updateStatus(id, status)
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: (updated) => {
          this.selectedDetail.update((current) =>
            current && current.alert.id === id
              ? { ...current, alert: updated }
              : current
          );
          this.pageData.update((current) => ({
            ...current,
            items: current.items.map((item) => (item.id === id ? updated : item))
          }));
          this.statusMessage.set(
            `Đã chuyển trạng thái hồ sơ #${id} sang: ${this.alertStatusLabel(updated.status)}.`
          );
          this.openDetail(id, true);
          this.loadAlerts();
        },
        error: (error: unknown) => this.detailError.set(httpErrorMessage(error))
      });
  }

  submitReview(id: number): void {
    this.saving.set(true);
    this.detailError.set('');
    this.statusMessage.set('');
    const nextAlertStatus: AlertStatus = this.isChecker()
      ? (this.reviewVerdict === 'CAN_XEM_THEM' ? 'DANG_XEM' : this.reviewNextStatus)
      : 'DANG_XEM';
    this.alertService
      .addReview(id, {
        verdict: this.reviewVerdict,
        note: this.reviewNote.trim(),
        nextAlertStatus
      })
      .pipe(finalize(() => this.saving.set(false)))
      .subscribe({
        next: () => {
          this.reviewNote = '';
          this.statusMessage.set(
            `Đã lưu biên bản rà soát. Trạng thái hồ sơ #${id}: ${this.alertStatusLabel(nextAlertStatus)}.`
          );
          this.openDetail(id, true);
          this.loadAlerts();
        },
        error: (error: unknown) => this.detailError.set(httpErrorMessage(error))
      });
  }

  private syncReviewNextStatusDefault(detail: AlertDetail): void {
    if (this.reviewVerdict === 'CAN_XEM_THEM') {
      this.reviewNextStatus = 'DANG_XEM';
    } else if (detail.alert.status === 'DANG_XEM') {
      this.reviewNextStatus = 'DA_DONG';
    } else {
      this.reviewNextStatus = 'DANG_XEM';
    }
  }
}
