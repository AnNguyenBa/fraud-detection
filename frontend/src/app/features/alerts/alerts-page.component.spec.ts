import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { BehaviorSubject, of } from 'rxjs';
import { AlertService } from '../../core/alert.service';
import { AlertDetail, AlertSummary, UserSession } from '../../core/api.models';
import { AuthService } from '../../core/auth.service';
import { AlertsPageComponent } from './alerts-page.component';

function buildAlertSummary(status: 'MOI' | 'DANG_XEM' | 'DA_DONG'): AlertSummary {
  return {
    id: 12,
    scoreId: 50,
    txnId: 100,
    txnAmount: 2500,
    txnTimeSec: 12000,
    txnStatus: 'DA_CHAM',
    status,
    riskLevel: 'CAO',
    fraudProbability: 92.5,
    anomalyScore: 98.1,
    finalScore: 89.2,
    prediction: 'FRAUD',
    modelVersion: 'v2',
    createdAt: '2026-12-25T10:00:00',
    latestReview: null
  };
}

function buildAlertDetail(status: 'MOI' | 'DANG_XEM' | 'DA_DONG'): AlertDetail {
  const alert = buildAlertSummary(status);
  return {
    alert,
    transaction: {
      id: 100,
      source: 'REALTIME',
      sourceSystem: null,
      sourceTransactionId: null,
      timeSec: 12000,
      amount: 2500,
      status: 'DA_CHAM',
      classLabel: null,
      createdAt: '2026-12-25T10:00:00',
      features: {},
      latestScore: null,
      scoreHistory: [],
      alert
    },
    score: {
      id: 50,
      modelVersion: 'v2',
      anomalyScore: 98.1,
      fraudProbability: 92.5,
      ruleScore: 70,
      finalScore: 89.2,
      riskLevel: 'CAO',
      isFraud: true,
      isAnomaly: true,
      prediction: 'FRAUD',
      thresholdUsed: 0.5,
      latencyMs: 12,
      correlationId: 'cid-1',
      explanationMethod: 'shap',
      topFeatures: [],
      localExplanations: [],
      ruleHits: [],
      scoredAt: '2026-12-25T10:00:00'
    },
    reviews: []
  };
}

describe('AlertsPageComponent', () => {
  function setup(roles: string[], initialStatus: 'MOI' | 'DANG_XEM' | 'DA_DONG') {
    const userSubject = new BehaviorSubject<UserSession | null>({
      username: roles.includes('ROLE_CHECKER') ? 'checker01' : 'maker01',
      roles
    });

    const alertServiceMock = jasmine.createSpyObj<AlertService>('AlertService', [
      'list',
      'getById',
      'updateStatus',
      'addReview'
    ]);

    let currentStatus: 'MOI' | 'DANG_XEM' | 'DA_DONG' = initialStatus;
    alertServiceMock.list.and.callFake(() =>
      of({
        items: [buildAlertSummary(currentStatus)],
        page: 0,
        size: 15,
        totalElements: 1,
        totalPages: 1
      })
    );
    alertServiceMock.getById.and.callFake(() => of(buildAlertDetail(currentStatus)));
    alertServiceMock.updateStatus.and.callFake((_id, status) => {
      currentStatus = status;
      return of(buildAlertSummary(status));
    });
    alertServiceMock.addReview.and.callFake((_id, payload) => {
      currentStatus = payload.nextAlertStatus ?? 'DA_DONG';
      return of({
        id: 1,
        alertId: 12,
        reviewerId: 1,
        reviewerUsername: roles.includes('ROLE_CHECKER') ? 'checker01' : 'maker01',
        verdict: payload.verdict,
        note: payload.note,
        reviewedAt: '2026-12-25T10:05:00'
      });
    });

    TestBed.configureTestingModule({
      imports: [AlertsPageComponent],
      providers: [
        provideRouter([]),
        { provide: AlertService, useValue: alertServiceMock },
        { provide: AuthService, useValue: { currentUser$: userSubject.asObservable() } }
      ]
    });

    const fixture = TestBed.createComponent(AlertsPageComponent);
    fixture.detectChanges();
    return { fixture, component: fixture.componentInstance, alertServiceMock };
  }

  it('allows Maker to push MOI alert to Chờ duyệt (DANG_XEM) and hides approval controls', () => {
    const { fixture, component, alertServiceMock } = setup(['ROLE_MAKER'], 'MOI');

    component.openDetail(12);
    fixture.detectChanges();

    const textBefore = fixture.nativeElement.textContent as string;
    expect(textBefore).toContain('Chưa xử lý');
    expect(textBefore).toContain('Đẩy duyệt');

    component.changeStatus(12, 'DANG_XEM');
    fixture.detectChanges();

    expect(alertServiceMock.updateStatus).toHaveBeenCalledWith(12, 'DANG_XEM');
    expect(component.selectedDetail()?.alert.status).toBe('DANG_XEM');
    expect(component.statusMessage()).toContain('Chờ duyệt');
  });

  it('blocks Checker from approving MOI alerts and allows approving Chờ duyệt (DANG_XEM) alerts', () => {
    const { fixture, component, alertServiceMock } = setup(['ROLE_CHECKER'], 'MOI');

    component.openDetail(12);
    fixture.detectChanges();

    const moiText = fixture.nativeElement.textContent as string;
    expect(moiText).toContain('không có quyền duyệt bản ghi chưa xử lý');

    // Simulate Maker pushed the record to Chờ duyệt (DANG_XEM)
    alertServiceMock.getById.and.returnValue(of(buildAlertDetail('DANG_XEM')));
    component.openDetail(12);
    fixture.detectChanges();

    expect(component.selectedDetail()?.alert.status).toBe('DANG_XEM');
    expect(component.reviewNextStatus).toBe('DA_DONG');

    component.changeStatus(12, 'DA_DONG');
    fixture.detectChanges();

    expect(alertServiceMock.updateStatus).toHaveBeenCalledWith(12, 'DA_DONG');
    expect(component.statusMessage()).toContain('Duyệt');
  });
});
