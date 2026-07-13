import { inject } from '@angular/core';
import { CanMatchFn, Router } from '@angular/router';
import { RAG_ENABLED } from './rag-feature.token';

export const ragFeatureGuard: CanMatchFn = () =>
  inject(RAG_ENABLED) ? true : inject(Router).createUrlTree(['/dashboard']);
