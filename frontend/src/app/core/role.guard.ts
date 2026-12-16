import { CanActivateFn, Router } from '@angular/router';
import { inject } from '@angular/core';
import { map } from 'rxjs';
import { AuthService } from './auth.service';

export const roleGuard: CanActivateFn = (route, state) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  const requiredRoles: unknown = route.data['roles'];

  if (!Array.isArray(requiredRoles)) {
    return true;
  }

  return auth.loadSession().pipe(
    map((session) => {
      const allowed = session?.roles.some((authority) => {
        const role = authority.startsWith('ROLE_')
          ? authority.slice('ROLE_'.length)
          : authority;
        return requiredRoles.includes(role);
      });

      return allowed
        ? true
        : router.createUrlTree([state.url === '/overview' ? '/sign-in' : '/overview']);
    })
  );
};
