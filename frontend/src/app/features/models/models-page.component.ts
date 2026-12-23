import {
  Component,
  ElementRef,
  OnDestroy,
  OnInit,
  ViewChild,
  inject,
  signal
} from '@angular/core';
import { FormsModule } from '@angular/forms';
import {
  BarController,
  BarElement,
  CategoryScale,
  Chart,
  Legend,
  LinearScale,
  Tooltip
} from 'chart.js';
import { forkJoin, finalize } from 'rxjs';
import {
  AbExperimentOverview,
  ModelComparisonEntry,
  ModelMetricsResponse,
  ModelRegistryResponse,
  RegistryVersionEntry
} from '../../core/api.models';
import { AuthService } from '../../core/auth.service';
import { DashboardService } from '../../core/dashboard.service';
import { formatInteger, formatNumber, formatPercent } from '../../core/formatters';
import { httpErrorMessage } from '../../core/http-error-message';
import { ModelPlatformService } from '../../core/model-platform.service';

Chart.register(BarController, BarElement, CategoryScale, LinearScale, Legend, Tooltip);

@Component({
  selector: 'app-models-page',
  standalone: true,
  imports: [FormsModule],
  templateUrl: './models-page.component.html',
  styleUrl: './models-page.component.scss'
})
export class ModelsPageComponent implements OnInit, OnDestroy {
  private readonly dashboardService = inject(DashboardService);
  private readonly platformService = inject(ModelPlatformService);
  private readonly auth = inject(AuthService);

  @ViewChild('comparisonCanvas') comparisonCanvas?: ElementRef<HTMLCanvasElement>;
  @ViewChild('importanceCanvas') importanceCanvas?: ElementRef<HTMLCanvasElement>;

  readonly loading = signal(true);
  readonly actionLoading = signal(false);
  readonly errorMessage = signal('');
  readonly actionMessage = signal('');
  readonly metrics = signal<ModelMetricsResponse | null>(null);
  readonly registry = signal<ModelRegistryResponse | null>(null);
  readonly experiment = signal<AbExperimentOverview | null>(null);
  readonly isManager = signal(false);

  abControl = 'v1';
  abCandidate = 'v2';
  abTrafficPercent = 0;
  abMinSamples = 30;
  abActive = false;

  readonly formatInteger = formatInteger;
  readonly formatNumber = formatNumber;
  readonly formatPercent = formatPercent;

  private charts: Chart[] = [];

  ngOnInit(): void {
    this.auth.loadSession().subscribe((session) => {
      const manager =
        session?.roles.some((r) => r.replace(/^ROLE_/, '') === 'QUAN_LY') ?? false;
      this.isManager.set(manager);
    });
    this.loadAll();
  }

  ngOnDestroy(): void {
    this.destroyCharts();
  }

  loadAll(): void {
    this.loading.set(true);
    this.errorMessage.set('');

    forkJoin({
      metrics: this.dashboardService.getModelMetrics(),
      registry: this.platformService.getRegistry(),
      experiment: this.platformService.getAbExperiment()
    })
      .pipe(finalize(() => this.loading.set(false)))
      .subscribe({
        next: ({ metrics, registry, experiment }) => {
          this.metrics.set(metrics);
          this.registry.set(registry);
          this.experiment.set(experiment);

          this.abControl = experiment.experiment.controlVersion;
          this.abCandidate = experiment.experiment.candidateVersion;
          this.abTrafficPercent = experiment.experiment.trafficPercent;
          this.abMinSamples = experiment.experiment.minSamplesRequired;
          this.abActive = experiment.experiment.active;

          setTimeout(() => this.renderCharts(metrics), 0);
        },
        error: (error: unknown) => this.errorMessage.set(httpErrorMessage(error))
      });
  }

  registryVersions(): RegistryVersionEntry[] {
    const reg = this.registry();
    if (!reg) {
      return [];
    }
    return Object.values(reg.versions);
  }

  comparisonEntries(): ModelComparisonEntry[] {
    const comp = this.metrics()?.model_comparison;
    if (!comp?.models) {
      return [];
    }
    return Object.values(comp.models);
  }

  promote(version: string): void {
    this.actionLoading.set(true);
    this.actionMessage.set('');
    this.errorMessage.set('');

    this.platformService
      .promoteModel(version, 'Promoted from Model Management console')
      .pipe(finalize(() => this.actionLoading.set(false)))
      .subscribe({
        next: () => {
          this.actionMessage.set(`Đã kích hoạt phiên bản ${version} làm mô hình chính.`);
          this.loadAll();
        },
        error: (error: unknown) => this.errorMessage.set(httpErrorMessage(error))
      });
  }

  rollback(): void {
    this.actionLoading.set(true);
    this.actionMessage.set('');
    this.errorMessage.set('');

    this.platformService
      .rollbackModel(undefined, 'Rollback from Model Management console')
      .pipe(finalize(() => this.actionLoading.set(false)))
      .subscribe({
        next: (reg) => {
          this.actionMessage.set(`Đã rollback về phiên bản ${reg.active_version}.`);
          this.loadAll();
        },
        error: (error: unknown) => this.errorMessage.set(httpErrorMessage(error))
      });
  }

  saveAbConfig(): void {
    this.actionLoading.set(true);
    this.actionMessage.set('');
    this.errorMessage.set('');

    this.platformService
      .updateAbExperiment({
        controlVersion: this.abControl,
        candidateVersion: this.abCandidate,
        trafficPercent: Number(this.abTrafficPercent),
        minSamplesRequired: Number(this.abMinSamples),
        active: this.abActive
      })
      .pipe(finalize(() => this.actionLoading.set(false)))
      .subscribe({
        next: (overview) => {
          this.experiment.set(overview);
          this.actionMessage.set('Đã cập nhật cấu hình A/B Testing.');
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

    const compModels = this.comparisonEntries();
    if (this.comparisonCanvas && compModels.length > 0) {
      this.charts.push(
        new Chart(this.comparisonCanvas.nativeElement, {
          type: 'bar',
          data: {
            labels: compModels.map((m) => m.model_name),
            datasets: [
              {
                label: 'Test PR-AUC (%)',
                data: compModels.map((m) => m.test_metrics.pr_auc * 100),
                backgroundColor: '#205da8',
                borderRadius: 4
              },
              {
                label: 'Test F1-score (%)',
                data: compModels.map((m) => m.test_metrics.f1_score * 100),
                backgroundColor: '#238263',
                borderRadius: 4
              },
              {
                label: 'Test ROC-AUC (%)',
                data: compModels.map((m) => m.test_metrics.roc_auc * 100),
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
