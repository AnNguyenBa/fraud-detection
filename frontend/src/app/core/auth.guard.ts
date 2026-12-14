import { CanActivateFn, Router } from '@angular/router';
import { inject } from '@angular/core';
import { map } from 'rxjs';
import { AuthService } from './auth.service';

export const authGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  const router = inject(Router);

  return auth.loadSession().pipe(
    map((session) =>
      session
        ? true
        : router.createUrlTree(['/sign-in'], {
            queryParams: { returnUrl: state.url }
          })
    )
  );
};
