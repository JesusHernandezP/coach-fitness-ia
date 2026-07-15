import { environment } from './environment.prod';

describe('environment.prod', () => {
  it('keeps rag disabled in production', () => {
    expect(environment.ragEnabled).toBe(false);
  });
});
