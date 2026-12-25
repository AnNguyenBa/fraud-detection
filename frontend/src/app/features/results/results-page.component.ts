import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ScoredTransaction } from '../../core/api.models';
import { formatNumber, riskBadgeClass, riskLabel } from '../../core/formatters';
import { ScoringResultStore } from '../../core/scoring-result.store';
import { ScoreVisualizationComponent } from './score-visualization.component';

export interface ResultEntry {
  item: ScoredTransaction;
  originalIndex: number;
}

@Component({
  selector: 'app-results-page',
  standalone: true,
  imports: [FormsModule, RouterLink, ScoreVisualizationComponent],
  templateUrl: './results-page.component.html',
  styleUrl: './results-page.component.scss'
})
export class ResultsPageComponent {
  readonly resultStore = inject(ScoringResultStore);

  readonly tablePage = signal(0);
  readonly tablePageSize = signal(20);
  readonly riskOnly = signal(false);
  readonly selectedEntry = signal<ResultEntry | null>(null);

  readonly formatNumber = formatNumber;
  readonly riskLabel = riskLabel;
  readonly riskBadgeClass = riskBadgeClass;

  readonly highRiskCount = computed(
    () => this.resultStore.results().filter((r) => r.result.risk_level === 'CAO').length
  );
  readonly mediumRiskCount = computed(
    () => this.resultStore.results().filter((r) => r.result.risk_level === 'TRUNG_BINH').length
  );
  readonly safeCount = computed(
    () => this.resultStore.results().filter((r) => r.result.risk_level === 'THAP').length
  );

  readonly filteredItems = computed<ResultEntry[]>(() => {
    const all = this.resultStore.results().map((item, originalIndex) => ({ item, originalIndex }));
    if (!this.riskOnly()) {
      return all;
    }
    return all.filter(
      ({ item }) =>
        item.result.risk_level === 'CAO' || item.result.risk_level === 'TRUNG_BINH'
    );
  });

  readonly tableTotalPages = computed(() =>
    Math.max(1, Math.ceil(this.filteredItems().length / this.tablePageSize()))
  );

  readonly pagedTableItems = computed(() => {
    const start = this.tablePage() * this.tablePageSize();
    return this.filteredItems().slice(start, start + this.tablePageSize());
  });

  readonly tableRangeStart = computed(() =>
    this.filteredItems().length === 0 ? 0 : this.tablePage() * this.tablePageSize() + 1
  );

  readonly tableRangeEnd = computed(() =>
    Math.min(this.filteredItems().length, (this.tablePage() + 1) * this.tablePageSize())
  );

  toggleRiskOnly(): void {
    this.riskOnly.update((v) => !v);
    this.tablePage.set(0);
  }

  goToTablePage(nextPage: number): void {
    if (nextPage >= 0 && nextPage < this.tableTotalPages()) {
      this.tablePage.set(nextPage);
    }
  }

  onTablePageSizeChange(size: number): void {
    this.tablePageSize.set(Number(size));
    this.tablePage.set(0);
  }

  openDetail(entry: ResultEntry): void {
    this.selectedEntry.set(entry);
  }

  closeDetail(): void {
    this.selectedEntry.set(null);
  }
}
