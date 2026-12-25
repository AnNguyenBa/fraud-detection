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
import { LiveStreamService } from '../core/live-stream.service';
import { ScoringResultStore } from '../core/scoring-result.store';

interface RouteMeta {
  group: string;
  title: string;
}

const ROUTE_META: Record<string, RouteMeta> = {
  '/overview': { group: 'Giám sát hằng ngày', title: 'Tổng quan rủi ro' },
  '/transactions': { group: 'Giám sát hằng ngày', title: 'Sổ giao dịch' },
  '/alerts': { group: 'Giám sát hằng ngày', title: 'Hồ sơ cảnh báo' },
  '/scoring': { group: 'Kiểm tra & Phân tích', title: 'Kiểm tra giao dịch' },
  '/results': { group: 'Kiểm tra & Phân tích', title: 'Kết quả phân tích' },
  '/models': { group: 'Vận hành & Đánh giá', title: 'Phiên bản đánh giá' },
  '/monitoring': { group: 'Vận hành & Đánh giá', title: 'Sức khỏe hệ thống' }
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
  private readonly liveStream = inject(LiveStreamService);
  private readonly resultStore = inject(ScoringResultStore);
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
    this.liveStream.stop();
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
      case 'CHECKER':
        return 'Người phê duyệt (Checker)';
      case 'MAKER':
        return 'Chuyên viên phân tích (Maker)';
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
    this.liveStream.stop();
    this.liveStream.clearLog();
    this.resultStore.setResults([]);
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
    this.currentMeta.set(ROUTE_META[path] ?? { group: 'Hệ thống', title: 'Giám sát rủi ro' });
  }
}
