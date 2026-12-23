import { AfterViewInit, Component, ElementRef, Input, OnDestroy, ViewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  ArcElement,
  BarController,
  BarElement,
  CategoryScale,
  Chart,
  LinearScale,
  Legend,
  Tooltip
} from 'chart.js';
import { ScoredTransaction } from '../../core/api.models';
import {
  predictionLabel,
  riskBadgeClass,
  riskLabel
} from '../../core/formatters';

Chart.register(ArcElement, BarController, BarElement, CategoryScale, LinearScale, Legend, Tooltip);

@Component({
  selector: 'app-score-visualization',
  standalone: true,
  imports: [RouterLink],
  templateUrl: './score-visualization.component.html',
  styleUrl: './score-visualization.component.scss'
})
export class ScoreVisualizationComponent implements AfterViewInit, OnDestroy {
  @Input({ required: true }) item!: ScoredTransaction;
  @Input({ required: true }) index = 0;
  @ViewChild('probabilityChart') probabilityCanvas?: ElementRef<HTMLCanvasElement>;
  @ViewChild('anomalyChart') anomalyCanvas?: ElementRef<HTMLCanvasElement>;
  @ViewChild('featuresChart') featuresCanvas?: ElementRef<HTMLCanvasElement>;

  readonly riskLabel = riskLabel;
  readonly riskBadgeClass = riskBadgeClass;
  readonly predictionLabel = predictionLabel;

  private readonly charts: Chart[] = [];

  ngAfterViewInit(): void {
    this.createGauge(this.probabilityCanvas, this.item.result.fraud_probability, '#c34b55');
    this.createGauge(this.anomalyCanvas, this.item.result.anomaly_score, '#d29a3d');
    this.createFeatureChart();
  }

  ngOnDestroy(): void {
    for (const chart of this.charts) {
      chart.destroy();
    }
  }

  formatNumber(value: number | null | undefined, digits = 2): string {
    return typeof value === 'number' && Number.isFinite(value)
      ? new Intl.NumberFormat('vi-VN', {
          minimumFractionDigits: digits,
          maximumFractionDigits: digits
        }).format(value)
      : '—';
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
              backgroundColor: [color, '#edf1f5'],
              borderWidth: 0,
              hoverOffset: 0
            }
          ]
        },
        options: {
          responsive: true,
          maintainAspectRatio: false,
          cutout: '79%',
          plugins: { legend: { display: false }, tooltip: { enabled: false } }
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
              data: features.map((feature) => feature.importance),
              backgroundColor: '#5e84ad',
              borderRadius: 4,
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
            x: { beginAtZero: true, grid: { color: '#edf1f5' }, ticks: { color: '#8794a2' } },
            y: { grid: { display: false }, ticks: { color: '#506275', font: { weight: 600 } } }
          }
        }
      })
    );
  }
}
