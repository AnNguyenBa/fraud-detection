import {
  Component,
  ElementRef,
  OnDestroy,
  OnInit,
  ViewChild,
  inject,
  signal
} from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  ArcElement,
  BarController,
  BarElement,
  CategoryScale,
  Chart,
  DoughnutController,
  Legend,
  LinearScale,
  LineController,
  LineElement,
  PointElement,
  Tooltip
} from 'chart.js';
import { Subscription, forkJoin, finalize } from 'rxjs';
import { AlertService } from '../../core/alert.service';
import { AlertSummary, DashboardSummary, TransactionSummary } from '../../core/api.models';
import { DashboardService } from '../../core/dashboard.service';
import {
  alertStatusBadgeClass,
  alertStatusLabel,
  formatDateTime,
  formatInteger,
  formatNumber,
  riskBadgeClass,
  riskLabel,
  txnStatusBadgeClass,
  txnStatusLabel
} from '../../core/formatters';
import { httpErrorMessage } from '../../core/http-error-message';
import { LiveStreamService } from '../../core/live-stream.service';
import { TransactionService } from '../../core/transaction.service';

Chart.register(
  ArcElement,
  BarController,
  BarElement,
  CategoryScale,
  DoughnutController,
  Legend,
  LinearScale,
  LineController,
  LineElement,
  PointElement,
  Tooltip
);

@Component({
  selector: 'app-dashboard-page',
  standalone: true,
  imports: [RouterLink],
  templateUrl: './dashboard-page.component.html',
  styleUrl: './dashboard-page.component.scss'
})
export class DashboardPageComponent implements OnInit, OnDestroy {
  private readonly dashboardService = inject(DashboardService);
  private readonly alertService = inject(AlertService);
  private readonly transactionService = inject(TransactionService);
  readonly liveStream = inject(LiveStreamService);

  @ViewChild('timeSeriesCanvas') timeSeriesCanvas?: ElementRef<HTMLCanvasElement>;
  @ViewChild('distributionCanvas') distributionCanvas?: ElementRef<HTMLCanvasElement>;

  readonly loading = signal(true);
  readonly errorMessage = signal('');
  readonly summary = signal<DashboardSummary | null>(null);
  readonly recentAlerts = signal<AlertSummary[]>([]);
  readonly recentTransactions = signal<TransactionSummary[]>([]);
  readonly lastUpdatedAt = signal<string | null>(null);

  readonly formatInteger = formatInteger;
  readonly formatNumber = formatNumber;
  readonly formatDateTime = formatDateTime;
  readonly riskLabel = riskLabel;
  readonly riskBadgeClass = riskBadgeClass;
  readonly alertStatusLabel = alertStatusLabel;
  readonly alertStatusBadgeClass = alertStatusBadgeClass;
  readonly txnStatusLabel = txnStatusLabel;
  readonly txnStatusBadgeClass = txnStatusBadgeClass;

  private charts: Chart[] = [];
  private streamSub?: Subscription;
  private loadSub?: Subscription;
  private chartTimerId: ReturnType<typeof setTimeout> | null = null;
  private destroyed = false;

  ngOnInit(): void {
    this.loadDashboard();
    this.streamSub = this.liveStream.tick$.subscribe(() => {
      this.loadDashboard(true);
    });
  }

  ngOnDestroy(): void {
    this.destroyed = true;
    this.streamSub?.unsubscribe();
    this.loadSub?.unsubscribe();
    if (this.chartTimerId !== null) {
      clearTimeout(this.chartTimerId);
      this.chartTimerId = null;
    }
    this.destroyCharts();
  }

  toggleLiveStream(): void {
    if (this.liveStream.running()) {
      this.liveStream.stop();
    } else {
      this.liveStream.start();
    }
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

  loadDashboard(silent = false): void {
    this.loadSub?.unsubscribe();
    if (!silent) {
      this.loading.set(true);
    }
    this.errorMessage.set('');

    this.loadSub = forkJoin({
      summary: this.dashboardService.getSummary(),
      alerts: this.alertService.list({ page: 0, size: 6 }),
      transactions: this.transactionService.list({
        page: 0,
        size: 6,
        sortBy: 'id',
        sortDir: 'desc'
      })
    })
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: ({ summary, alerts, transactions }) => {
          if (this.destroyed) {
            return;
          }
          this.summary.set(summary);
          this.recentAlerts.set(alerts.items ?? []);
          this.recentTransactions.set(transactions.items ?? []);
          this.lastUpdatedAt.set(new Date().toISOString());
          if (this.chartTimerId !== null) {
            clearTimeout(this.chartTimerId);
          }
          this.chartTimerId = setTimeout(() => {
            this.chartTimerId = null;
            if (!this.destroyed) {
              this.renderCharts(summary, !silent);
            }
          }, 0);
        },
        error: (error: unknown) => {
          this.errorMessage.set(httpErrorMessage(error));
        }
      });
  }

  private destroyCharts(): void {
    for (const chart of this.charts) {
      chart.destroy();
    }
    this.charts = [];
  }

  private renderCharts(summary: DashboardSummary, animate = true): void {
    this.destroyCharts();

    if (this.timeSeriesCanvas && summary.timeSeries.length > 0) {
      this.charts.push(
        new Chart(this.timeSeriesCanvas.nativeElement, {
          type: 'bar',
          data: {
            labels: summary.timeSeries.map((point) => point.label),
            datasets: [
              {
                label: 'Giao dịch an toàn',
                data: summary.timeSeries.map((point) => point.normalTransactions),
                backgroundColor: '#1b5299',
                borderRadius: 2
              },
              {
                label: 'Giao dịch rủi ro cao',
                data: summary.timeSeries.map((point) => point.fraudTransactions),
                backgroundColor: '#b91c1c',
                borderRadius: 2
              }
            ]
          },
          options: {
            responsive: true,
            maintainAspectRatio: false,
            animation: animate ? undefined : false,
            plugins: {
              legend: { position: 'bottom', labels: { boxWidth: 12, font: { size: 12 } } }
            },
            scales: {
              x: {
                stacked: true,
                grid: { display: false },
                title: { display: true, text: 'Khung giờ giao dịch', color: '#475569', font: { size: 12 } }
              },
              y: {
                stacked: true,
                beginAtZero: true,
                ticks: { precision: 0 },
                title: { display: true, text: 'Số giao dịch', color: '#526277', font: { size: 11 } }
              }
            }
          }
        })
      );
    }

    const totalClassified =
      summary.normalTransactions + summary.suspiciousTransactions + summary.fraudTransactions;
    if (this.distributionCanvas && totalClassified > 0) {
      this.charts.push(
        new Chart(this.distributionCanvas.nativeElement, {
          type: 'doughnut',
          data: {
            labels: ['An toàn', 'Cần lưu ý', 'Rủi ro cao'],
            datasets: [
              {
                data: [
                  summary.normalTransactions,
                  summary.suspiciousTransactions,
                  summary.fraudTransactions
                ],
                backgroundColor: ['#157347', '#b45309', '#b91c1c'],
                borderColor: '#ffffff',
                borderWidth: 2
              }
            ]
          },
          options: {
            responsive: true,
            maintainAspectRatio: false,
            animation: animate ? undefined : false,
            cutout: '64%',
            plugins: {
              legend: { position: 'bottom', labels: { boxWidth: 12, font: { size: 11 } } }
            }
          }
        })
      );
    }
  }
}
