import { AsyncPipe, NgIf } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { finalize } from 'rxjs';
import { AuthService } from '../core/auth.service';
import { httpErrorMessage } from '../core/http-error-message';

@Component({
  selector: 'app-shell',
  standalone: true,
  imports: [AsyncPipe, NgIf, RouterLink, RouterLinkActive, RouterOutlet],
  templateUrl: './app-shell.component.html',
  styleUrl: './app-shell.component.scss'
})
export class AppShellComponent {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  readonly session$ = this.auth.currentUser$;
  readonly mobileNavOpen = signal(false);
  readonly logoutError = signal('');
  readonly loggingOut = signal(false);

  closeNav(): void {
    this.mobileNavOpen.set(false);
  }

  roleLabel(role: string): string {
    switch (role.replace(/^ROLE_/, '')) {
      case 'QUAN_LY':
        return 'Quản trị viên';
      case 'NHAN_VIEN':
        return 'Nhân viên';
      default:
        return role || 'Người dùng';
    }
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
}
