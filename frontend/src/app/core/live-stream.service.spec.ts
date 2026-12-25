import { TestBed } from '@angular/core/testing';
import { of } from 'rxjs';
import { LiveStreamService } from './live-stream.service';
import { ScoringService } from './scoring.service';

describe('LiveStreamService', () => {
  let service: LiveStreamService;
  let scoringSpy: jasmine.SpyObj<ScoringService>;

  beforeEach(() => {
    scoringSpy = jasmine.createSpyObj<ScoringService>('ScoringService', ['score']);
    scoringSpy.score.and.returnValue(
      of({
        status: 'SUCCESS',
        total: 1,
        model_version: 'v2',
        latency_ms: 14.5,
        results: [
          {
            anomaly_score: 72.1,
            fraud_probability: 88.4,
            is_fraud: true,
            risk_level: 'CAO',
            prediction: 'FRAUD',
            top_features: [],
            model_version: 'v2',
            txn_id: 101,
            alert_id: 55
          }
        ]
      })
    );

    TestBed.configureTestingModule({
      providers: [{ provide: ScoringService, useValue: scoringSpy }]
    });
    service = TestBed.inject(LiveStreamService);
  });

  afterEach(() => {
    service.stop();
  });

  it('builds valid 30-feature transactions across scenarios', () => {
    const txn = service.buildSampleTransaction('HIGH_RISK');
    expect(txn.time).toBeGreaterThan(0);
    expect(txn.amount).toBeGreaterThan(0);
    for (let i = 1; i <= 28; i++) {
      expect(Number.isFinite(txn[`v${i}`])).toBeTrue();
    }
  });

  it('records stream events and increments counters when sending a simulated transaction', () => {
    service.sendSingle();
    expect(scoringSpy.score).toHaveBeenCalledTimes(1);
    expect(service.totalSent()).toBe(1);
    expect(service.fraudDetectedCount()).toBe(1);
    expect(service.alertsCreatedCount()).toBe(1);
    expect(service.events()[0]?.txnId).toBe(101);
  });
});
