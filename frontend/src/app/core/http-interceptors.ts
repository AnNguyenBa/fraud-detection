import {
  HttpErrorResponse,
  HttpInterceptorFn
} from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, throwError } from 'rxjs';

export const credentialsInterceptor: HttpInterceptorFn = (request, next) =>
  next(request.clone({ withCredentials: true }));

export const httpErrorInterceptor: HttpInterceptorFn = (request, next) => {
  const router = inject(Router);

  return next(request).pipe(
    catchError((error: unknown) => {
      const isSessionProbe = request.url.includes('/api/auth/me');
      if (
        !isSessionProbe &&
        error instanceof HttpErrorResponse &&
        (error.status === 401 ||
          (error.status === 200 &&
            request.url.includes('/api/') &&
            error.error instanceof SyntaxError))
      ) {
        void router.navigate(['/sign-in']);
      }

      return throwError(() => error);
    })
  );
};
