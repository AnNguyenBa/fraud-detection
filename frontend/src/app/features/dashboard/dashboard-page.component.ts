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
import { forkJoin, finalize } from 'rxjs';
import { AlertService } from '../../core/alert.service';
import { AlertSummary, DashboardSummary } from '../../core/api.models';
import { DashboardService } from '../../core/dashboard.service';
import {
  alertStatusBadgeClass,
  alertStatusLabel,
  formatDateTime,
  formatInteger,
  formatNumber,
  riskBadgeClass,
  riskLabel
} from '../../core/formatters';
import { httpErrorMessage } from '../../core/http-error-message';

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

  @ViewChild('timeSeriesCanvas') timeSeriesCanvas?: ElementRef<HTMLCanvasElement>;
  @ViewChild('distributionCanvas') distributionCanvas?: ElementRef<HTMLCanvasElement>;

  readonly loading = signal(true);
  readonly errorMessage = signal('');
  readonly summary = signal<DashboardSummary | null>(null);
  readonly recentAlerts = signal<AlertSummary[]>([]);

  readonly formatInteger = formatInteger;
  readonly formatNumber = formatNumber;
  readonly formatDateTime = formatDateTime;
  readonly riskLabel = riskLabel;
  readonly riskBadgeClass = riskBadgeClass;
  readonly alertStatusLabel = alertStatusLabel;
  readonly alertStatusBadgeClass = alertStatusBadgeClass;

  private charts: Chart[] = [];

  ngOnInit(): void {
    this.loadDashboard();
  }

  ngOnDestroy(): void {
    this.destroyCharts();
  }

  loadDashboard(): void {
    this.loading.set(true);
    this.errorMessage.set('');

    forkJoin({
      summary: this.dashboardService.getSummary(),
      alerts: this.alertService.list({ page: 0, size: 5 })
    })
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: ({ summary, alerts }) => {
          this.summary.set(summary);
          this.recentAlerts.set(alerts.items ?? []);
          setTimeout(() => this.renderCharts(summary), 0);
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

  private renderCharts(summary: DashboardSummary): void {
    this.destroyCharts();

    if (this.timeSeriesCanvas && summary.timeSeries.length > 0) {
      this.charts.push(
        new Chart(this.timeSeriesCanvas.nativeElement, {
          type: 'bar',
          data: {
            labels: summary.timeSeries.map((point) => point.label),
            datasets: [
              {
                label: 'Giao dịch bình thường',
                data: summary.timeSeries.map((point) => point.normalTransactions),
                backgroundColor: '#3b82b6',
                borderRadius: 4
              },
              {
                label: 'Giao dịch gian lận',
                data: summary.timeSeries.map((point) => point.fraudTransactions),
                backgroundColor: '#c33f4b',
                borderRadius: 4
              }
            ]
          },
          options: {
            responsive: true,
            maintainAspectRatio: false,
            plugins: {
              legend: { position: 'bottom' }
            },
            scales: {
              x: { stacked: true, grid: { display: false } },
              y: { stacked: true, beginAtZero: true, ticks: { precision: 0 } }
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
            labels: ['Bình thường (Thấp)', 'Nghi ngờ (Trung bình)', 'Gian lận (Cao)'],
            datasets: [
              {
                data: [
                  summary.normalTransactions,
                  summary.suspiciousTransactions,
                  summary.fraudTransactions
                ],
                backgroundColor: ['#238263', '#bc7b19', '#c33f4b'],
                borderWidth: 0
              }
            ]
          },
          options: {
            responsive: true,
            maintainAspectRatio: false,
            cutout: '68%',
            plugins: {
              legend: { position: 'bottom' }
            }
          }
        })
      );
    }
  }
}
