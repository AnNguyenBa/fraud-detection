import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { finalize } from 'rxjs';
import {
  PagedResponse,
  TransactionDetail,
  TransactionSummary
} from '../../core/api.models';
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

  featureEntries(features: Record<string, number>): Array<[string, number]> {
    return Object.entries(features).sort(
      ([a], [b]) => Number(a.slice(1)) - Number(b.slice(1))
    );
  }
}
