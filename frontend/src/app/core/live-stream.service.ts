import { Injectable, OnDestroy, inject, signal } from '@angular/core';
import { Subject, finalize } from 'rxjs';
import { ScoringTransaction } from './api.models';
import { httpErrorMessage } from './http-error-message';
import { ScoringService } from './scoring.service';

export type StreamScenario = 'MIXED' | 'HIGH_RISK' | 'NORMAL';

export interface StreamEventLog {
  seq: number;
  timestamp: string;
  txnId: number | null;
  alertId: number | null;
  amount: number;
  fraudProbability: number;
  anomalyScore: number;
  riskLevel: string;
  prediction: string;
  modelVersion: string;
  latencyMs: number | null;
}

@Injectable({ providedIn: 'root' })
export class LiveStreamService implements OnDestroy {
  private readonly scoringService = inject(ScoringService);

  readonly running = signal(false);
  readonly inFlight = signal(false);
  readonly scenario = signal<StreamScenario>('MIXED');
  readonly intervalMs = signal<number>(2500);
  readonly totalSent = signal(0);
  readonly fraudDetectedCount = signal(0);
  readonly alertsCreatedCount = signal(0);
  readonly lastError = signal('');
  readonly events = signal<StreamEventLog[]>([]);

  private readonly tickSubject = new Subject<StreamEventLog>();
  readonly tick$ = this.tickSubject.asObservable();

  private timerId: ReturnType<typeof setInterval> | null = null;
  private sequence = 0;
  private simTimeSec = 172000;

  ngOnDestroy(): void {
    this.stop();
  }

  start(): void {
    if (this.running()) {
      return;
    }
    this.lastError.set('');
    this.running.set(true);
    this.dispatchOne();
    this.timerId = setInterval(() => {
      if (!this.inFlight()) {
        this.dispatchOne();
      }
    }, this.intervalMs());
  }

  stop(): void {
    if (this.timerId !== null) {
      clearInterval(this.timerId);
      this.timerId = null;
    }
    this.running.set(false);
  }

  setScenario(next: StreamScenario): void {
    this.scenario.set(next);
  }

  setIntervalMs(ms: number): void {
    this.intervalMs.set(ms);
    if (this.running()) {
      this.stop();
      this.start();
    }
  }

  clearLog(): void {
    this.events.set([]);
    this.totalSent.set(0);
    this.fraudDetectedCount.set(0);
    this.alertsCreatedCount.set(0);
    this.lastError.set('');
  }

  sendSingle(): void {
    if (!this.inFlight()) {
      this.lastError.set('');
      this.dispatchOne();
    }
  }

  buildSampleTransaction(mode: StreamScenario = this.scenario()): ScoringTransaction {
    const roll = Math.random();
    let profile: 'NORMAL' | 'SUSPICIOUS' | 'FRAUD';

    if (mode === 'HIGH_RISK') {
      profile = roll < 0.65 ? 'FRAUD' : roll < 0.9 ? 'SUSPICIOUS' : 'NORMAL';
    } else if (mode === 'NORMAL') {
      profile = roll < 0.92 ? 'NORMAL' : 'SUSPICIOUS';
    } else {
      profile = roll < 0.65 ? 'NORMAL' : roll < 0.85 ? 'SUSPICIOUS' : 'FRAUD';
    }

    this.simTimeSec += Math.floor(5 + Math.random() * 45);
    const txn: ScoringTransaction = {
      time: this.simTimeSec,
      amount: 0
    };

    for (let i = 1; i <= 28; i++) {
      txn[`v${i}`] = Number(((Math.random() - 0.5) * 1.4).toFixed(4));
    }

    if (profile === 'NORMAL') {
      txn.amount = Number((8 + Math.random() * 240).toFixed(2));
      return txn;
    }

    if (profile === 'SUSPICIOUS') {
      txn.amount = Number((580 + Math.random() * 1950).toFixed(2));
      txn['v4'] = Number((1.8 + Math.random() * 1.6).toFixed(4));
      txn['v10'] = Number((-2.1 - Math.random() * 1.5).toFixed(4));
      txn['v12'] = Number((-2.2 - Math.random() * 1.8).toFixed(4));
      txn['v14'] = Number((-2.4 - Math.random() * 1.8).toFixed(4));
      return txn;
    }

    // FRAUD profile modeled after anomalous PCA components in credit-card fraud
    txn.amount = Number((120 + Math.random() * 2600).toFixed(2));
    txn['v1'] = Number((-2.8 - Math.random() * 2.5).toFixed(4));
    txn['v2'] = Number((2.2 + Math.random() * 2.1).toFixed(4));
    txn['v3'] = Number((-3.8 - Math.random() * 2.8).toFixed(4));
    txn['v4'] = Number((3.1 + Math.random() * 2.4).toFixed(4));
    txn['v7'] = Number((-3.2 - Math.random() * 2.2).toFixed(4));
    txn['v10'] = Number((-4.1 - Math.random() * 3.0).toFixed(4));
    txn['v11'] = Number((2.6 + Math.random() * 2.2).toFixed(4));
    txn['v12'] = Number((-4.8 - Math.random() * 3.2).toFixed(4));
    txn['v14'] = Number((-5.5 - Math.random() * 3.8).toFixed(4));
    txn['v16'] = Number((-3.4 - Math.random() * 2.5).toFixed(4));
    txn['v17'] = Number((-5.2 - Math.random() * 3.6).toFixed(4));
    return txn;
  }

  private dispatchOne(): void {
    const sample = this.buildSampleTransaction();
    this.inFlight.set(true);

    this.scoringService
      .score({ transactions: [sample] })
      .pipe(finalize(() => this.inFlight.set(false)))
      .subscribe({
        next: (response) => {
          const result = response.results?.[0];
          if (!result) {
            return;
          }
          this.sequence += 1;
          this.totalSent.update((v) => v + 1);
          if (result.risk_level === 'CAO' || result.is_fraud || result.prediction === 'FRAUD') {
            this.fraudDetectedCount.update((v) => v + 1);
          }
          if (result.alert_id) {
            this.alertsCreatedCount.update((v) => v + 1);
          }

          const entry: StreamEventLog = {
            seq: this.sequence,
            timestamp: result.scored_at || new Date().toISOString(),
            txnId: result.txn_id ?? null,
            alertId: result.alert_id ?? null,
            amount: sample.amount,
            fraudProbability: result.fraud_probability,
            anomalyScore: result.anomaly_score,
            riskLevel: result.risk_level ?? 'THAP',
            prediction: result.prediction ?? 'NORMAL',
            modelVersion: result.model_version,
            latencyMs: response.latency_ms ?? null
          };

          this.events.update((prev) => [entry, ...prev].slice(0, 25));
          this.tickSubject.next(entry);
        },
        error: (error: unknown) => {
          this.lastError.set(httpErrorMessage(error));
          this.stop();
        }
      });
  }
}
