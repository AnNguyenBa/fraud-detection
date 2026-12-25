import { AsyncPipe, NgIf } from '@angular/common';
import { Component, OnDestroy, OnInit, inject, signal } from '@angular/core';
import {
  NavigationEnd,
  Router,
  RouterLink,
  RouterLinkActive,
  RouterOutlet
} from '@angular/router';
import { Subscription, filter, finalize } from 'rxjs';
import { AuthService } from '../core/auth.service';
import { httpErrorMessage } from '../core/http-error-message';

interface RouteMeta {
  group: string;
  title: string;
}

const ROUTE_META: Record<string, RouteMeta> = {
  '/overview': { group: 'Giám sát', title: 'Tổng quan hệ thống' },
  '/transactions': { group: 'Giám sát', title: 'Quản lý giao dịch' },
  '/alerts': { group: 'Giám sát', title: 'Cảnh báo gian lận' },
  '/scoring': { group: 'Phân tích', title: 'Phát hiện gian lận' },
  '/results': { group: 'Phân tích', title: 'Kết quả chấm điểm' },
  '/models': { group: 'Quản trị mô hình', title: 'Quản lý mô hình & Registry' },
  '/monitoring': { group: 'Quản trị mô hình', title: 'Giám sát & Data Drift' }
};

@Component({
  selector: 'app-shell',
  standalone: true,
  imports: [AsyncPipe, NgIf, RouterLink, RouterLinkActive, RouterOutlet],
  templateUrl: './app-shell.component.html',
  styleUrl: './app-shell.component.scss'
})
export class AppShellComponent implements OnInit, OnDestroy {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private navSub?: Subscription;

  readonly session$ = this.auth.currentUser$;
  readonly mobileNavOpen = signal(false);
  readonly logoutError = signal('');
  readonly loggingOut = signal(false);
  readonly currentMeta = signal<RouteMeta>(ROUTE_META['/overview']);

  ngOnInit(): void {
    this.syncRouteMeta(this.router.url);
    this.navSub = this.router.events
      .pipe(filter((event): event is NavigationEnd => event instanceof NavigationEnd))
      .subscribe((event) => this.syncRouteMeta(event.urlAfterRedirects));
  }

  ngOnDestroy(): void {
    this.navSub?.unsubscribe();
  }

  closeNav(): void {
    this.mobileNavOpen.set(false);
  }

  roleCode(roles: string[]): string {
    const first = roles[0] || '';
    return first.replace(/^ROLE_/, '') || 'USER';
  }

  roleLabel(role: string): string {
    switch (role.replace(/^ROLE_/, '')) {
      case 'QUAN_LY':
        return 'Quản trị hệ thống (QUAN_LY)';
      case 'NHAN_VIEN':
        return 'Chuyên viên giám sát (NHAN_VIEN)';
      default:
        return role || 'Người dùng';
    }
  }

  hasRole(roles: string[], expected: string): boolean {
    return roles.some((r) => r.replace(/^ROLE_/, '') === expected);
  }

  logout(): void {
    this.logoutError.set('');
    this.loggingOut.set(true);
    this.auth
      .logout()
      .pipe(finalize(() => this.loggingOut.set(false)))
      .subscribe({
        next: () => void this.router.navigate(['/sign-in']),
        error: (error: unknown) => this.logoutError.set(httpErrorMessage(error))
      });
  }

  private syncRouteMeta(url: string): void {
    const path = url.split('?')[0];
    this.currentMeta.set(ROUTE_META[path] ?? { group: 'Hệ thống', title: 'Giám sát gian lận' });
  }
}
