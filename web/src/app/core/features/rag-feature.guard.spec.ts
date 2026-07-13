import { TestBed } from '@angular/core/testing';
import { provideRouter, Route, Router, UrlTree } from '@angular/router';
import { ragFeatureGuard } from './rag-feature.guard';
import { RAG_ENABLED } from './rag-feature.token';

describe('ragFeatureGuard', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: RAG_ENABLED, useValue: true },
      ],
    });
  });

  it('allows matching when RAG is enabled', () => {
    TestBed.overrideProvider(RAG_ENABLED, { useValue: true });

    const result = TestBed.runInInjectionContext(() => ragFeatureGuard({} as Route, []));

    expect(result).toBe(true);
  });

  it('redirects direct access when RAG is disabled', () => {
    TestBed.overrideProvider(RAG_ENABLED, { useValue: false });
    const router = TestBed.inject(Router);

    const result = TestBed.runInInjectionContext(() => ragFeatureGuard({} as Route, []));

    expect(router.serializeUrl(result as UrlTree)).toBe('/dashboard');
  });
});
