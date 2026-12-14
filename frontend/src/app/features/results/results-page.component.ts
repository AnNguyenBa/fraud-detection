import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ScoringResultStore } from '../../core/scoring-result.store';
import { ScoreVisualizationComponent } from './score-visualization.component';

@Component({
  selector: 'app-results-page',
  standalone: true,
  imports: [RouterLink, ScoreVisualizationComponent],
  templateUrl: './results-page.component.html',
  styleUrl: './results-page.component.scss'
})
export class ResultsPageComponent {
  readonly resultStore = inject(ScoringResultStore);
}
