import {
  AfterViewInit,
  Component,
  ElementRef,
  Input,
  OnChanges,
  OnDestroy,
  SimpleChanges,
  ViewChild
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
  Tooltip
} from 'chart.js';
import { LocalExplanationFeature, ScoredTransaction } from '../../core/api.models';
import {
  predictionLabel,
  riskBadgeClass,
  riskLabel
} from '../../core/formatters';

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
  selector: 'app-score-visualization',
  standalone: true,
  imports: [RouterLink],
  templateUrl: './score-visualization.component.html',
  styleUrl: './score-visualization.component.scss'
})
export class ScoreVisualizationComponent implements AfterViewInit, OnChanges, OnDestroy {
  @Input({ required: true }) item!: ScoredTransaction;
  @Input({ required: true }) index = 0;
  @ViewChild('probabilityChart') probabilityCanvas?: ElementRef<HTMLCanvasElement>;
  @ViewChild('anomalyChart') anomalyCanvas?: ElementRef<HTMLCanvasElement>;
  @ViewChild('localShapChart') localShapCanvas?: ElementRef<HTMLCanvasElement>;
  @ViewChild('featuresChart') featuresCanvas?: ElementRef<HTMLCanvasElement>;

  readonly riskLabel = riskLabel;
  readonly riskBadgeClass = riskBadgeClass;
  readonly predictionLabel = predictionLabel;

  private charts: Chart[] = [];
  private viewReady = false;

  ngAfterViewInit(): void {
    this.viewReady = true;
    this.renderAllCharts();
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (this.viewReady && changes['item']) {
      setTimeout(() => this.renderAllCharts(), 0);
    }
  }

  ngOnDestroy(): void {
    this.destroyCharts();
  }

  private destroyCharts(): void {
    for (const chart of this.charts) {
      chart.destroy();
    }
    this.charts = [];
  }

  private renderAllCharts(): void {
    this.destroyCharts();
    if (!this.item) {
      return;
    }
    this.createGauge(this.probabilityCanvas, this.item.result.fraud_probability, '#b91c1c');
    this.createGauge(this.anomalyCanvas, this.item.result.anomaly_score, '#b45309');
    this.createLocalShapChart();
    this.createFeatureChart();
  }

  formatNumber(value: number | null | undefined, digits = 2): string {
    return typeof value === 'number' && Number.isFinite(value)
      ? new Intl.NumberFormat('vi-VN', {
          minimumFractionDigits: digits,
          maximumFractionDigits: digits
        }).format(value)
      : '—';
  }

  sortedLocalExplanations(): LocalExplanationFeature[] {
    const items = this.item.result.local_explanations ?? [];
    return [...items].sort((a, b) => Math.abs(b.shap_value) - Math.abs(a.shap_value));
  }

  featureEntries(): Array<[string, number]> {
    return Object.entries(this.item.input)
      .filter(([name]) => name.startsWith('v'))
      .sort(([left], [right]) => Number(left.slice(1)) - Number(right.slice(1)));
  }

  private createGauge(
    canvas: ElementRef<HTMLCanvasElement> | undefined,
    rawValue: number,
    color: string
  ): void {
    if (!canvas || !Number.isFinite(rawValue)) {
      return;
    }

    const value = Math.max(0, Math.min(100, rawValue));
    this.charts.push(
      new Chart(canvas.nativeElement, {
        type: 'doughnut',
        data: {
          labels: ['Điểm mô hình', 'Phần còn lại'],
          datasets: [
            {
              data: [value, 100 - value],
              backgroundColor: [color, '#e6ebf1'],
              borderWidth: 0,
              hoverOffset: 0
            }
          ]
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          cutout: '78%',
          plugins: { legend: { display: false }, tooltip: { enabled: false } }
        }
      })
    );
  }

  private createLocalShapChart(): void {
    const canvas = this.localShapCanvas;
    const explanations = this.sortedLocalExplanations();
    if (!canvas || !explanations.length) {
      return;
    }

    this.charts.push(
      new Chart(canvas.nativeElement, {
        type: 'bar',
        data: {
          labels: explanations.map((exp) => exp.feature.toUpperCase()),
          datasets: [
            {
              label: 'SHAP Value',
              data: explanations.map((exp) => exp.shap_value),
              backgroundColor: explanations.map((exp) =>
                exp.shap_value >= 0 ? '#b91c1c' : '#157347'
              ),
              borderRadius: 2,
              barThickness: 14
            }
          ]
        },
        options: {
          indexAxis: 'y',
          responsive: true,
          maintainAspectRatio: false,
          plugins: {
            legend: { display: false },
            tooltip: {
              callbacks: {
                label: (ctx) => {
                  const exp = explanations[ctx.dataIndex];
                  const sign = exp.shap_value >= 0 ? '+' : '';
                  return `SHAP: ${sign}${this.formatNumber(exp.shap_value, 4)} (Giá trị: ${this.formatNumber(exp.value, 4)})`;
                }
              }
            }
          },
          scales: {
            x: {
              grid: { color: '#e6ebf1' },
              ticks: { color: '#526277' }
            },
            y: {
              grid: { display: false },
              ticks: { color: '#0f172a', font: { weight: 600 } }
            }
          }
        }
      })
    );
  }

  private createFeatureChart(): void {
    const canvas = this.featuresCanvas;
    const features = this.item.result.top_features ?? [];
    if (!canvas || !features.length) {
      return;
    }

    this.charts.push(
      new Chart(canvas.nativeElement, {
        type: 'bar',
        data: {
          labels: features.map((feature) => feature.feature.toUpperCase()),
          datasets: [
            {
              label: 'Global Importance',
              data: features.map((feature) => feature.importance),
              backgroundColor: '#1b5299',
              borderRadius: 2,
              barThickness: 13
            }
          ]
        },
        options: {
          indexAxis: 'y',
          responsive: true,
          maintainAspectRatio: false,
          plugins: { legend: { display: false } },
          scales: {
            x: { beginAtZero: true, grid: { color: '#e6ebf1' }, ticks: { color: '#526277' } },
            y: { grid: { display: false }, ticks: { color: '#0f172a', font: { weight: 600 } } }
          }
        }
      })
    );
  }
}
