import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import {
  PagedResponse,
  TransactionDetail,
  TransactionSummary
} from '../../core/api.models';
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
  txnStatusBadgeClass,
  txnStatusLabel
} from '../../core/formatters';
import { httpErrorMessage } from '../../core/http-error-message';
import { TransactionService } from '../../core/transaction.service';

interface FeatureGroup {
  label: string;
  entries: Array<[string, number]>;
}

@Component({
  selector: 'app-transactions-page',
  standalone: true,
  imports: [FormsModule, RouterLink],
  templateUrl: './transactions-page.component.html',
  styleUrl: './transactions-page.component.scss'
})
export class TransactionsPageComponent implements OnInit {
  private readonly transactionService = inject(TransactionService);

  readonly loading = signal(false);
  readonly exporting = signal(false);
  readonly detailLoading = signal(false);
  readonly scoringId = signal<number | null>(null);
  readonly errorMessage = signal('');
  readonly detailError = signal('');

  readonly pageData = signal<PagedResponse<TransactionSummary>>({
    items: [],
    page: 0,
    size: 15,
    totalElements: 0,
    totalPages: 0
  });
  readonly selectedDetail = signal<TransactionDetail | null>(null);

  search = '';
  statusFilter = '';
  riskFilter = '';
  sourceFilter = '';
  sortBy = 'id';
  sortDir: 'asc' | 'desc' = 'desc';
  page = 0;
  readonly pageSize = 15;

  readonly formatNumber = formatNumber;
  readonly formatInteger = formatInteger;
  readonly formatDateTime = formatDateTime;
  readonly riskLabel = riskLabel;
  readonly riskBadgeClass = riskBadgeClass;
  readonly txnStatusLabel = txnStatusLabel;
  readonly txnStatusBadgeClass = txnStatusBadgeClass;
  readonly alertStatusLabel = alertStatusLabel;
  readonly alertStatusBadgeClass = alertStatusBadgeClass;
  readonly predictionLabel = predictionLabel;

  ngOnInit(): void {
    this.loadTransactions();
  }

  applyFilters(): void {
    this.page = 0;
    this.loadTransactions();
  }

  resetFilters(): void {
    this.search = '';
    this.statusFilter = '';
    this.riskFilter = '';
    this.sourceFilter = '';
    this.sortBy = 'id';
    this.sortDir = 'desc';
    this.page = 0;
    this.loadTransactions();
  }

  goToPage(targetPage: number): void {
    if (targetPage < 0 || targetPage >= this.pageData().totalPages) {
      return;
    }
    this.page = targetPage;
    this.loadTransactions();
  }

  loadTransactions(): void {
    this.loading.set(true);
    this.errorMessage.set('');

    this.transactionService
      .list({
        page: this.page,
        size: this.pageSize,
        sortBy: this.sortBy,
        sortDir: this.sortDir,
        status: this.statusFilter || undefined,
        riskLevel: this.riskFilter || undefined,
        source: this.sourceFilter || undefined,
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

    this.transactionService
      .list({
        page: 0,
        size: 100,
        sortBy: this.sortBy,
        sortDir: this.sortDir,
        status: this.statusFilter || undefined,
        riskLevel: this.riskFilter || undefined,
        source: this.sourceFilter || undefined,
        search: this.search || undefined
      })
      .pipe(finalize(() => this.exporting.set(false)))
      .subscribe({
        next: (response) => {
          const headers = [
            'Transaction ID',
            'Source',
            'Source Transaction ID',
            'Amount',
            'Time (s)',
            'Created At',
            'Status',
            'Fraud Probability (%)',
            'Anomaly Score',
            'Final Score',
            'Risk Level',
            'Prediction',
            'Model Version',
            'Alert ID',
            'Alert Status'
          ];
          const rows = (response.items ?? []).map((item) => [
            item.id,
            item.source,
            item.sourceTransactionId ?? '',
            item.amount,
            item.timeSec,
            item.createdAt,
            this.txnStatusLabel(item.status),
            item.latestScore?.fraudProbability ?? '',
            item.latestScore?.anomalyScore ?? '',
            item.latestScore?.finalScore ?? '',
            item.latestScore ? this.riskLabel(item.latestScore.riskLevel) : '',
            item.latestScore?.prediction ?? '',
            item.latestScore?.modelVersion ?? '',
            item.alertId ?? '',
            item.alertStatus ? this.alertStatusLabel(item.alertStatus) : ''
          ]);
          downloadCsvFile(`giao-dich-${csvTimestampSuffix()}.csv`, headers, rows);
        },
        error: (error: unknown) => this.errorMessage.set(httpErrorMessage(error))
      });
  }

  openDetail(id: number): void {
    this.detailLoading.set(true);
    this.detailError.set('');
    this.transactionService
      .getById(id)
      .pipe(finalize(() => this.detailLoading.set(false)))
      .subscribe({
        next: (detail) => this.selectedDetail.set(detail),
        error: (error: unknown) => this.detailError.set(httpErrorMessage(error))
      });
  }

  closeDetail(): void {
    this.selectedDetail.set(null);
    this.detailError.set('');
  }

  scoreTransaction(id: number): void {
    this.scoringId.set(id);
    this.detailError.set('');
    this.transactionService
      .scoreExisting(id)
      .pipe(finalize(() => this.scoringId.set(null)))
      .subscribe({
        next: (detail) => {
          this.selectedDetail.set(detail);
          this.loadTransactions();
        },
        error: (error: unknown) => this.detailError.set(httpErrorMessage(error))
      });
  }

  groupedFeatures(features: Record<string, number>): FeatureGroup[] {
    const sorted = Object.entries(features).sort(
      ([a], [b]) => Number(a.slice(1)) - Number(b.slice(1))
    );
    return [
      { label: 'Nhóm chỉ số V1 – V7', entries: sorted.slice(0, 7) },
      { label: 'Nhóm chỉ số V8 – V14', entries: sorted.slice(7, 14) },
      { label: 'Nhóm chỉ số V15 – V21', entries: sorted.slice(14, 21) },
      { label: 'Nhóm chỉ số V22 – V28', entries: sorted.slice(21, 28) }
    ].filter((g) => g.entries.length > 0);
  }

  sourceLabel(source: string): string {
    switch (source) {
      case 'REALTIME':
        return 'Trực tuyến';
      case 'ORACLE':
        return 'Hệ thống lõi';
      case 'CSV':
        return 'Tải từ tệp';
      default:
        return source || '—';
    }
  }
}
