import { Injectable, signal } from '@angular/core';
import { ScoredTransaction } from './api.models';

@Injectable({ providedIn: 'root' })
export class ScoringResultStore {
  readonly results = signal<ScoredTransaction[]>([]);

  setResults(results: ScoredTransaction[]): void {
    this.results.set(results);
  }
}
