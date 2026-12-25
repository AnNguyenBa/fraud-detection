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
import { Subscription, forkJoin, finalize } from 'rxjs';
import {
  AbExperimentOverview,
  ModelComparisonEntry,
  ModelMetricsResponse,
  ModelRegistryResponse,
  RegistryVersionEntry
} from '../../core/api.models';
import { AuthService } from '../../core/auth.service';
import { DashboardService } from '../../core/dashboard.service';
import {
  formatDateTime,
  formatInteger,
  formatNumber,
  formatPercent
} from '../../core/formatters';
import { httpErrorMessage } from '../../core/http-error-message';
import { ModelPlatformService } from '../../core/model-platform.service';

Chart.register(BarController, BarElement, CategoryScale, LinearScale, Legend, Tooltip);

export interface PendingModelAction {
  type: 'promote' | 'rollback';
  targetVersion: string;
  currentActive: string | null;
}

export interface RegistryHistoryItem {
  action: string;
  transition: string;
  reason: string;
  timestamp: string;
}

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
  readonly isChecker = signal(false);
  readonly lastUpdatedAt = signal<string | null>(null);
  readonly pendingAction = signal<PendingModelAction | null>(null);

  actionReason = '';

  abControl = 'v1';
  abCandidate = 'v2';
  abTrafficPercent = 0;
  abMinSamples = 30;
  abActive = false;

  readonly formatInteger = formatInteger;
  readonly formatNumber = formatNumber;
  readonly formatPercent = formatPercent;
  readonly formatDateTime = formatDateTime;

  private charts: Chart[] = [];
  private sessionSub?: Subscription;

  ngOnInit(): void {
    this.sessionSub = this.auth.currentUser$.subscribe((session) => {
      const checker =
        session?.roles.some((r) => r.replace(/^ROLE_/, '') === 'CHECKER') ?? false;
      this.isChecker.set(checker);
    });
    this.loadAll();
  }

  ngOnDestroy(): void {
    this.sessionSub?.unsubscribe();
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
          this.lastUpdatedAt.set(new Date().toISOString());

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

  registryHistory(): RegistryHistoryItem[] {
    const history = this.registry()?.history ?? [];
    return [...history].reverse().map((entry) => {
      const action = String(entry['action'] ?? '—');
      const fromVersion = entry['from_version'] ? String(entry['from_version']) : null;
      const toVersion = entry['to_version'] ? String(entry['to_version']) : null;
      const singleVersion = entry['version'] ? String(entry['version']) : null;
      const transition =
        fromVersion || toVersion
          ? `${fromVersion ?? '—'} → ${toVersion ?? '—'}`
          : (singleVersion ?? '—');
      const reason = String(entry['reason'] ?? entry['notes'] ?? '—');
      const timestamp = entry['timestamp_utc'] ? String(entry['timestamp_utc']) : '';

      return { action, transition, reason, timestamp };
    });
  }

  historyActionBadgeClass(action: string): string {
    switch (action) {
      case 'PROMOTE':
      case 'REGISTER_AND_PROMOTE':
        return 'badge-success';
      case 'ROLLBACK':
        return 'badge-warning';
      default:
        return 'badge-info';
    }
  }

  versionStatusLabel(status: string): string {
    switch (status) {
      case 'ACTIVE':
        return 'Đang áp dụng';
      case 'CANDIDATE':
        return 'Đang thử nghiệm';
      case 'ARCHIVED':
        return 'Đã lưu trữ';
      default:
        return status || '—';
    }
  }

  historyActionLabel(action: string): string {
    switch (action) {
      case 'PROMOTE':
        return 'Kích hoạt phiên bản';
      case 'REGISTER_AND_PROMOTE':
        return 'Đăng ký & Kích hoạt';
      case 'ROLLBACK':
        return 'Khôi phục phiên bản cũ';
      case 'REGISTER':
        return 'Đăng ký phiên bản mới';
      default:
        return action;
    }
  }

  comparisonEntries(): ModelComparisonEntry[] {
    const comp = this.metrics()?.model_comparison;
    if (!comp?.models) {
      return [];
    }
    return Object.values(comp.models);
  }

  openPromoteModal(version: string): void {
    if (!this.isChecker()) {
      return;
    }
    this.actionReason = '';
    this.pendingAction.set({
      type: 'promote',
      targetVersion: version,
      currentActive: this.registry()?.active_version ?? null
    });
  }

  openRollbackModal(): void {
    const previous = this.registry()?.previous_version;
    if (!this.isChecker() || !previous) {
      return;
    }
    this.actionReason = '';
    this.pendingAction.set({
      type: 'rollback',
      targetVersion: previous,
      currentActive: this.registry()?.active_version ?? null
    });
  }

  cancelModal(): void {
    this.pendingAction.set(null);
    this.actionReason = '';
  }

  confirmModalAction(): void {
    const action = this.pendingAction();
    if (!action || !this.isChecker()) {
      return;
    }

    const reason =
      this.actionReason.trim() ||
      (action.type === 'promote'
        ? 'Promoted from Model Management console'
        : 'Rollback from Model Management console');

    this.actionLoading.set(true);
    this.actionMessage.set('');
    this.errorMessage.set('');

    const request$ =
      action.type === 'promote'
        ? this.platformService.promoteModel(action.targetVersion, reason)
        : this.platformService.rollbackModel(undefined, reason);

    request$
      .pipe(
        finalize(() => {
          this.actionLoading.set(false);
          this.pendingAction.set(null);
          this.actionReason = '';
        })
      )
      .subscribe({
        next: (reg) => {
          if (action.type === 'promote') {
            this.actionMessage.set(
              `Đã kích hoạt phiên bản ${action.targetVersion} làm mô hình chính.`
            );
          } else {
            this.actionMessage.set(`Đã rollback về phiên bản ${reg.active_version}.`);
          }
          this.loadAll();
        },
        error: (error: unknown) => this.errorMessage.set(httpErrorMessage(error))
      });
  }

  saveAbConfig(): void {
    if (!this.isChecker()) {
      return;
    }

    const traffic = Number(this.abTrafficPercent);
    const minSamples = Number(this.abMinSamples);
    if (!Number.isFinite(traffic) || traffic < 0 || traffic > 100) {
      this.errorMessage.set('Tỷ lệ phân luồng Candidate phải nằm trong khoảng từ 0 đến 100%.');
      return;
    }
    if (!Number.isFinite(minSamples) || minSamples < 10) {
      this.errorMessage.set('Số mẫu tối thiểu mỗi nhánh phải từ 10 trở lên.');
      return;
    }
    if (this.abActive && this.abControl === this.abCandidate) {
      this.errorMessage.set('Khi kích hoạt A/B Routing, phiên bản Control và Candidate nên khác nhau.');
      return;
    }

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
                label: 'Độ chính xác bắt gian lận (%)',
                data: compModels.map((m) => m.test_metrics.pr_auc * 100),
                backgroundColor: '#1b5299',
                borderRadius: 2
              },
              {
                label: 'Độ cân bằng tổng thể (%)',
                data: compModels.map((m) => m.test_metrics.f1_score * 100),
                backgroundColor: '#157347',
                borderRadius: 2
              },
              {
                label: 'Độ phân tách rủi ro (%)',
                data: compModels.map((m) => m.test_metrics.roc_auc * 100),
                backgroundColor: '#b45309',
                borderRadius: 2
              }
            ]
          },
          options: {
            responsive: true,
            maintainAspectRatio: false,
            plugins: { legend: { position: 'bottom' } },
            scales: {
              x: { grid: { display: false } },
              y: {
                beginAtZero: true,
                max: 100,
                grid: { color: '#e6ebf1' },
                ticks: { callback: (v) => `${v}%` }
              }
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
            labels: data.feature_importances.map((f) => f.feature.toUpperCase()),
            datasets: [
              {
                label: 'Global Feature Importance',
                data: data.feature_importances.map((f) => f.importance),
                backgroundColor: '#13294b',
                borderRadius: 2
              }
            ]
          },
          options: {
            indexAxis: 'y',
            responsive: true,
            maintainAspectRatio: false,
            plugins: { legend: { display: false } },
            scales: {
              x: { beginAtZero: true, grid: { color: '#e6ebf1' } },
              y: { grid: { display: false } }
            }
          }
        })
      );
    }
  }
}
