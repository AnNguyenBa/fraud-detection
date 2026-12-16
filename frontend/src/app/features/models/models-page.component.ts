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
  BarController,
  BarElement,
  CategoryScale,
  Chart,
  Legend,
  LinearScale,
  Tooltip
} from 'chart.js';
import { finalize } from 'rxjs';
import { ModelMetricsResponse } from '../../core/api.models';
import { DashboardService } from '../../core/dashboard.service';
import { formatInteger, formatPercent } from '../../core/formatters';
import { httpErrorMessage } from '../../core/http-error-message';

Chart.register(BarController, BarElement, CategoryScale, LinearScale, Legend, Tooltip);

@Component({
  selector: 'app-models-page',
  standalone: true,
  templateUrl: './models-page.component.html',
  styleUrl: './models-page.component.scss'
})
export class ModelsPageComponent implements OnInit, OnDestroy {
  private readonly dashboardService = inject(DashboardService);

  @ViewChild('comparisonCanvas') comparisonCanvas?: ElementRef<HTMLCanvasElement>;
  @ViewChild('importanceCanvas') importanceCanvas?: ElementRef<HTMLCanvasElement>;

  readonly loading = signal(true);
  readonly errorMessage = signal('');
  readonly metrics = signal<ModelMetricsResponse | null>(null);

  readonly formatInteger = formatInteger;
  readonly formatPercent = formatPercent;

  private charts: Chart[] = [];

  ngOnInit(): void {
    this.loadMetrics();
  }

  ngOnDestroy(): void {
    this.destroyCharts();
  }

  loadMetrics(): void {
    this.loading.set(true);
    this.errorMessage.set('');

    this.dashboardService
      .getModelMetrics()
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: (response) => {
          this.metrics.set(response);
          setTimeout(() => this.renderCharts(response), 0);
        },
        error: (error: unknown) => this.errorMessage.set(httpErrorMessage(error))
      });
  }

  private destroyCharts(): void {
    for (const chart of this.charts) {
      chart.destroy();
    }
    this.charts = [];
  }

  private renderCharts(data: ModelMetricsResponse): void {
    this.destroyCharts();

    const rf = data.random_forest;
    const inf = data.isolation_forest;
    if (this.comparisonCanvas && rf && inf) {
      this.charts.push(
        new Chart(this.comparisonCanvas.nativeElement, {
          type: 'bar',
          data: {
            labels: ['Precision', 'Recall', 'F1-score', 'ROC-AUC', 'PR-AUC'],
            datasets: [
              {
                label: 'Random Forest',
                data: [
                  rf.precision * 100,
                  rf.recall * 100,
                  rf.f1_score * 100,
                  (rf.roc_auc ?? 0) * 100,
                  rf.pr_auc * 100
                ],
                backgroundColor: '#205da8',
                borderRadius: 4
              },
              {
                label: 'Isolation Forest',
                data: [
                  inf.precision * 100,
                  inf.recall * 100,
                  inf.f1_score * 100,
                  (inf.roc_auc ?? 0) * 100,
                  inf.pr_auc * 100
                ],
                backgroundColor: '#bc7b19',
                borderRadius: 4
              }
            ]
          },
          options: {
            responsive: true,
            maintainAspectRatio: false,
            plugins: { legend: { position: 'bottom' } },
            scales: {
              y: { beginAtZero: true, max: 100, ticks: { callback: (v) => `${v}%` } }
            }
          }
        })
      );
    }

    if (this.importanceCanvas && data.feature_importances.length > 0) {
      this.charts.push(
        new Chart(this.importanceCanvas.nativeElement, {
          type: 'bar',
          data: {
            labels: data.feature_importances.map((f) => f.feature),
            datasets: [
              {
                label: 'Feature Importance',
                data: data.feature_importances.map((f) => f.importance),
                backgroundColor: '#3b82b6',
                borderRadius: 4
              }
            ]
          },
          options: {
            indexAxis: 'y',
            responsive: true,
            maintainAspectRatio: false,
            plugins: { legend: { display: false } },
            scales: { x: { beginAtZero: true } }
          }
        })
      );
    }
  }
}
