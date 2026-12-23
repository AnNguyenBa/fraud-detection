import { Routes } from '@angular/router';
import { authGuard } from './core/auth.guard';
import { roleGuard } from './core/role.guard';

export const routes: Routes = [
  {
    path: 'sign-in',
    loadComponent: () =>
      import('./features/auth/login-page.component').then((module) => module.LoginPageComponent)
  },
  {
    path: '',
    loadComponent: () =>
      import('./layout/app-shell.component').then((module) => module.AppShellComponent),
    canActivate: [authGuard],
    children: [
      { path: '', pathMatch: 'full', redirectTo: 'overview' },
      {
        path: 'overview',
        loadComponent: () =>
          import('./features/dashboard/dashboard-page.component').then(
            (module) => module.DashboardPageComponent
          ),
        canActivate: [roleGuard],
        data: { roles: ['QUAN_LY', 'NHAN_VIEN'] }
      },
      {
        path: 'scoring',
        loadComponent: () =>
          import('./features/scoring/scoring-page.component').then(
            (module) => module.ScoringPageComponent
          ),
        canActivate: [roleGuard],
        data: { roles: ['QUAN_LY', 'NHAN_VIEN'] }
      },
      {
        path: 'results',
        loadComponent: () =>
          import('./features/results/results-page.component').then(
            (module) => module.ResultsPageComponent
          ),
        canActivate: [roleGuard],
        data: { roles: ['QUAN_LY', 'NHAN_VIEN'] }
      },
      {
        path: 'transactions',
        loadComponent: () =>
          import('./features/transactions/transactions-page.component').then(
            (module) => module.TransactionsPageComponent
          ),
        canActivate: [roleGuard],
        data: { roles: ['QUAN_LY', 'NHAN_VIEN'] }
      },
      {
        path: 'alerts',
        loadComponent: () =>
          import('./features/alerts/alerts-page.component').then(
            (module) => module.AlertsPageComponent
          ),
        canActivate: [roleGuard],
        data: { roles: ['QUAN_LY', 'NHAN_VIEN'] }
      },
      {
        path: 'models',
        loadComponent: () =>
          import('./features/models/models-page.component').then(
            (module) => module.ModelsPageComponent
          ),
        canActivate: [roleGuard],
        data: { roles: ['QUAN_LY', 'NHAN_VIEN'] }
      },
      {
        path: 'monitoring',
        loadComponent: () =>
          import('./features/monitoring/monitoring-page.component').then(
            (module) => module.MonitoringPageComponent
          ),
        canActivate: [roleGuard],
        data: { roles: ['QUAN_LY', 'NHAN_VIEN'] }
      }
    ]
  },
  { path: '**', redirectTo: 'overview' }
];
