import {
  Component,
  ElementRef,
  OnDestroy,
  OnInit,
  ViewChild,
  inject,
  signal
} from '@angular/core';
import {
  ArcElement,
  BarController,
  BarElement,
  CategoryScale,
  Chart,
  DoughnutController,
  Legend,
  LinearScale,
  Tooltip
} from 'chart.js';
import { Subscription, finalize } from 'rxjs';
import { MonitoringSummaryResponse } from '../../core/api.models';
import { formatDateTime, formatInteger, formatNumber, formatPercent } from '../../core/formatters';
import { httpErrorMessage } from '../../core/http-error-message';
import { ModelPlatformService } from '../../core/model-platform.service';

Chart.register(
  ArcElement,
  BarController,
  BarElement,
  CategoryScale,
  DoughnutController,
  Legend,
  LinearScale,
  Tooltip
);

@Component({
  selector: 'app-monitoring-page',
  standalone: true,
  templateUrl: './monitoring-page.component.html',
  styleUrl: './monitoring-page.component.scss'
})
export class MonitoringPageComponent implements OnInit, OnDestroy {
  private readonly platformService = inject(ModelPlatformService);

  @ViewChild('probDistCanvas') probDistCanvas?: ElementRef<HTMLCanvasElement>;
  @ViewChild('riskDistCanvas') riskDistCanvas?: ElementRef<HTMLCanvasElement>;

  readonly loading = signal(true);
  readonly errorMessage = signal('');
  readonly summary = signal<MonitoringSummaryResponse | null>(null);
  readonly lastUpdatedAt = signal<string | null>(null);

  readonly formatInteger = formatInteger;
  readonly formatNumber = formatNumber;
  readonly formatPercent = formatPercent;
  readonly formatDateTime = formatDateTime;

  private charts: Chart[] = [];
  private loadSub?: Subscription;
  private chartTimerId: ReturnType<typeof setTimeout> | null = null;
  private destroyed = false;

  ngOnInit(): void {
    this.loadSummary();
  }

  ngOnDestroy(): void {
    this.destroyed = true;
    this.loadSub?.unsubscribe();
    if (this.chartTimerId !== null) {
      clearTimeout(this.chartTimerId);
      this.chartTimerId = null;
    }
    this.destroyCharts();
  }

  loadSummary(): void {
    this.loadSub?.unsubscribe();
    this.loading.set(true);
    this.errorMessage.set('');

    this.loadSub = this.platformService
      .getMonitoringSummary()
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: (response) => {
          if (this.destroyed) {
            return;
          }
          this.summary.set(response);
          this.lastUpdatedAt.set(new Date().toISOString());
          if (this.chartTimerId !== null) {
            clearTimeout(this.chartTimerId);
          }
          this.chartTimerId = setTimeout(() => {
            this.chartTimerId = null;
            if (!this.destroyed) {
              this.renderCharts(response);
            }
          }, 0);
        },
        error: (error: unknown) => this.errorMessage.set(httpErrorMessage(error))
      });
  }

  driftBadgeClass(status: string): string {
    switch (status) {
      case 'NO_DRIFT':
        return 'badge-success';
      case 'MODERATE_DRIFT':
        return 'badge-warning';
      case 'SIGNIFICANT_DRIFT':
        return 'badge-danger';
      default:
        return 'badge-info';
    }
  }

  driftStatusLabel(status: string): string {
    switch (status) {
      case 'NO_DRIFT':
        return 'Ổn định';
      case 'MODERATE_DRIFT':
        return 'Biến động nhẹ';
      case 'SIGNIFICANT_DRIFT':
        return 'Biến động mạnh';
      case 'INSUFFICIENT_DATA':
        return 'Đang thu thập mẫu';
      default:
        return status || '—';
    }
  }

  private destroyCharts(): void {
    for (const chart of this.charts) {
      chart.destroy();
    }
    this.charts = [];
  }

  private renderCharts(data: MonitoringSummaryResponse): void {
    this.destroyCharts();

    if (this.probDistCanvas && data.probability_distribution?.length) {
      this.charts.push(
        new Chart(this.probDistCanvas.nativeElement, {
          type: 'bar',
          data: {
            labels: data.probability_distribution.map((b) => b.bucket),
            datasets: [
              {
                label: 'Số giao dịch',
                data: data.probability_distribution.map((b) => b.count),
                backgroundColor: '#1b5299',
                borderRadius: 2
              }
            ]
          },
          options: {
            responsive: true,
            maintainAspectRatio: false,
            plugins: { legend: { display: false } },
            scales: {
              x: { grid: { display: false } },
              y: { beginAtZero: true, grid: { color: '#e6ebf1' }, ticks: { precision: 0 } }
            }
          }
        })
      );
    }

    const r = data.risk_level_distribution || {};
    const totalRisk = (r['THAP'] || 0) + (r['TRUNG_BINH'] || 0) + (r['CAO'] || 0);
    if (this.riskDistCanvas && totalRisk > 0) {
      this.charts.push(
        new Chart(this.riskDistCanvas.nativeElement, {
          type: 'doughnut',
          data: {
            labels: ['An toàn', 'Cần lưu ý', 'Rủi ro cao'],
            datasets: [
              {
                data: [r['THAP'] || 0, r['TRUNG_BINH'] || 0, r['CAO'] || 0],
                backgroundColor: ['#157347', '#b45309', '#b91c1c'],
                borderWidth: 0
              }
            ]
          },
          options: {
            responsive: true,
            maintainAspectRatio: false,
            cutout: '66%',
            plugins: { legend: { position: 'bottom' } }
          }
        })
      );
    }
  }
}
