import { ScoreVisualizationComponent } from './score-visualization.component';

describe('ScoreVisualizationComponent', () => {
  it('formats numbers using Vietnamese separators and decimal marks', () => {
    const component = new ScoreVisualizationComponent();

    expect(component.formatNumber(1234.56)).toBe('1.234,56');
  });

  it('shows a placeholder for non-finite score values', () => {
    const component = new ScoreVisualizationComponent();

    expect(component.formatNumber(Number.NaN)).toBe('—');
  });
});
