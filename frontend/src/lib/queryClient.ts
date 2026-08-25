import { QueryClient } from '@tanstack/react-query';

import { ApiError } from './http';
import type {
  AuditLogParams,
  PageParams,
  PullRequestListParams,
  ReviewFindingParams,
  SecurityFindingParams,
  WebhookDeliveryParams,
} from './api';
import type { MetricPeriod, Uuid } from '../types/api';

/**
 * The query client, and the key vocabulary for every cache entry in the app.
 */
export const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      /**
       * Half a minute. Analysis results are produced by a background worker, so
       * "fresh" is a matter of seconds rather than milliseconds - and a dashboard
       * that refetches eleven queries every time a tab regains focus is worse than
       * one showing numbers from twenty seconds ago.
       */
      staleTime: 30_000,
      gcTime: 5 * 60_000,
      refetchOnWindowFocus: false,

      /**
       * Retry only what retrying can fix.
       *
       * The default retries everything three times, which turns a 404 into three
       * 404s and a validation failure into a slow validation failure. `isRetryable`
       * is true for a dropped connection, a 429 and a 5xx - the cases where the
       * request was fine and the moment was not.
       */
      retry: (failureCount, error) => {
        if (error instanceof ApiError && !error.isRetryable) {
          return false;
        }
        return failureCount < 2;
      },
      retryDelay: (attempt) => Math.min(1000 * 2 ** attempt, 8000),
    },
    mutations: {
      // Mutations are not idempotent here - a retried "queue an analysis" is a
      // second analysis. The user gets an error and a button to press again.
      retry: false,
    },
  },
});

/* ---------------------------------------------------------------------------
 * Query keys.
 *
 * Centralised because invalidation is the part that goes wrong: triaging a
 * finding has to refresh the review, the security list and the dashboard totals,
 * and a key spelled inline in a component is a key nobody else can invalidate.
 * Every group starts with the same literal prefix, so `invalidateQueries({
 * queryKey: qk.reviews.all })` reaches all of them.
 *
 * Parameter objects go in the key as-is. TanStack hashes them
 * order-independently, so `{page: 1, size: 20}` and `{size: 20, page: 1}` are the
 * same entry.
 * ------------------------------------------------------------------------- */
export const qk = {
  auth: {
    all: ['auth'] as const,
    me: () => ['auth', 'me'] as const,
    providers: () => ['auth', 'providers'] as const,
  },

  repositories: {
    all: ['repositories'] as const,
    list: () => ['repositories', 'list'] as const,
    connectable: () => ['repositories', 'connectable'] as const,
    detail: (id: Uuid) => ['repositories', 'detail', id] as const,
    members: (id: Uuid) => ['repositories', 'members', id] as const,
  },

  pullRequests: {
    all: ['pullRequests'] as const,
    list: (params: PullRequestListParams) => ['pullRequests', 'list', params] as const,
    detail: (id: Uuid) => ['pullRequests', 'detail', id] as const,
    files: (id: Uuid) => ['pullRequests', 'files', id] as const,
    file: (id: Uuid, fileId: Uuid) => ['pullRequests', 'file', id, fileId] as const,
  },

  reviews: {
    all: ['reviews'] as const,
    detail: (id: Uuid) => ['reviews', 'detail', id] as const,
    findings: (id: Uuid, params: ReviewFindingParams) => ['reviews', 'findings', id, params] as const,
    finding: (findingId: Uuid) => ['reviews', 'finding', findingId] as const,
    securityFindings: (id: Uuid) => ['reviews', 'securityFindings', id] as const,
    latest: (pullRequestId: Uuid) => ['reviews', 'latest', pullRequestId] as const,
    history: (pullRequestId: Uuid) => ['reviews', 'history', pullRequestId] as const,
    forRepository: (repositoryId: Uuid, params: PageParams) =>
      ['reviews', 'forRepository', repositoryId, params] as const,
  },

  security: {
    all: ['security'] as const,
    list: (params: SecurityFindingParams) => ['security', 'list', params] as const,
    summary: () => ['security', 'summary'] as const,
    vulnerabilityTypes: () => ['security', 'vulnerabilityTypes'] as const,
  },

  analytics: {
    all: ['analytics'] as const,
    overview: () => ['analytics', 'overview'] as const,
    repository: (id: Uuid) => ['analytics', 'repository', id] as const,
    developer: (id: Uuid, period: MetricPeriod) => ['analytics', 'developer', id, period] as const,
    team: (period: MetricPeriod) => ['analytics', 'team', period] as const,
  },

  webhooks: {
    all: ['webhooks'] as const,
    deliveries: (params: WebhookDeliveryParams) => ['webhooks', 'deliveries', params] as const,
    queue: () => ['webhooks', 'queue'] as const,
  },

  audit: {
    all: ['audit'] as const,
    list: (params: AuditLogParams) => ['audit', 'list', params] as const,
    actions: () => ['audit', 'actions'] as const,
  },
};

/**
 * Everything an analysis run touches.
 *
 * Queueing an analysis, or triaging one of its findings, changes numbers on five
 * screens. Listing them once here is the difference between a dashboard that
 * updates and one where the user learns to press refresh.
 */
export async function invalidateAnalysis(): Promise<void> {
  await Promise.all([
    queryClient.invalidateQueries({ queryKey: qk.reviews.all }),
    queryClient.invalidateQueries({ queryKey: qk.pullRequests.all }),
    queryClient.invalidateQueries({ queryKey: qk.security.all }),
    queryClient.invalidateQueries({ queryKey: qk.analytics.all }),
    queryClient.invalidateQueries({ queryKey: qk.repositories.all }),
  ]);
}
