import { http } from './http';
import type {
  AnalysisQueuedResponse,
  AnalyticsOverviewResponse,
  AuditLogResponse,
  AuthProvidersResponse,
  AuthResponse,
  CodeReviewResponse,
  ConnectRepositoryRequest,
  ConnectableRepositoryResponse,
  CountByLabelResponse,
  DeveloperAnalyticsResponse,
  DeveloperMetricResponse,
  DiagnosticMap,
  FindingCategory,
  FindingStatus,
  LoginRequest,
  MetricPeriod,
  PageResponse,
  PullRequestFileResponse,
  PullRequestResponse,
  PullRequestState,
  RegisterRequest,
  RepositoryAnalyticsResponse,
  RepositoryMemberResponse,
  RepositoryResponse,
  ReviewFindingResponse,
  SecurityFindingResponse,
  Severity,
  SimulateWebhookRequest,
  SyncResultResponse,
  UpdateRepositorySettingsRequest,
  UserResponse,
  Uuid,
  WebhookEventResponse,
  WebhookEventStatus,
} from '../types/api';

/**
 * Every call the app makes, in one place and typed.
 *
 * Thin on purpose - each function is a URL, its parameters and its response type,
 * and nothing else. No caching, no retries, no error handling: TanStack Query does
 * the first two and `http.ts` normalises the third. A function here that also
 * decided when to refetch would be a second, invisible cache.
 *
 * Paths are relative to the `/api` base in `http.ts`.
 */

type Params = Record<string, unknown>;

/** Paging, as every paged endpoint on the backend accepts it (0-based). */
export interface PageParams {
  page?: number;
  size?: number;
}

async function get<T>(url: string, params?: Params): Promise<T> {
  // axios drops undefined params, so an unset filter simply is not sent - which
  // is what the backend's `required = false` parameters expect.
  const { data } = await http.get<T>(url, { params });
  return data;
}

async function post<T>(url: string, body?: unknown): Promise<T> {
  const { data } = await http.post<T>(url, body);
  return data;
}

async function patch<T>(url: string, body?: unknown): Promise<T> {
  const { data } = await http.patch<T>(url, body);
  return data;
}

/* --- Auth ---------------------------------------------------------------- */

export const authApi = {
  register: (body: RegisterRequest) => post<AuthResponse>('/auth/register', body),
  login: (body: LoginRequest) => post<AuthResponse>('/auth/login', body),

  /** Second half of the GitHub handoff: the code from the callback URL for a token. */
  exchangeOAuthCode: (code: string) => post<AuthResponse>('/auth/oauth/exchange', { code }),

  /** Public. Read before the login screen renders, to know whether GitHub is usable. */
  providers: () => get<AuthProvidersResponse>('/auth/providers'),

  me: () => get<UserResponse>('/auth/me'),
};

/* --- Repositories -------------------------------------------------------- */

export const repositoriesApi = {
  list: () => get<RepositoryResponse[]>('/repositories'),

  /** Not yet connected, from GitHub (or the mock client in demo mode). */
  connectable: () => get<ConnectableRepositoryResponse[]>('/repositories/connectable'),

  get: (id: Uuid) => get<RepositoryResponse>(`/repositories/${id}`),
  members: (id: Uuid) => get<RepositoryMemberResponse[]>(`/repositories/${id}/members`),

  connect: (body: ConnectRepositoryRequest) => post<RepositoryResponse>('/repositories/connect', body),

  updateSettings: (id: Uuid, body: UpdateRepositorySettingsRequest) =>
    patch<RepositoryResponse>(`/repositories/${id}/settings`, body),

  sync: (id: Uuid) => post<SyncResultResponse>(`/repositories/${id}/sync`),
  registerWebhook: (id: Uuid) => post<RepositoryResponse>(`/repositories/${id}/webhook`),

  removeWebhook: async (id: Uuid): Promise<RepositoryResponse> => {
    const { data } = await http.delete<RepositoryResponse>(`/repositories/${id}/webhook`);
    return data;
  },

  /** 204, no body. The repository is deactivated, not deleted - analysis history stays. */
  disconnect: async (id: Uuid): Promise<void> => {
    await http.delete<void>(`/repositories/${id}`);
  },
};

/* --- Pull requests ------------------------------------------------------- */

export interface PullRequestListParams extends PageParams {
  repositoryId?: Uuid;
  state?: PullRequestState;
}

export const pullRequestsApi = {
  list: (params: PullRequestListParams = {}) =>
    get<PageResponse<PullRequestResponse>>('/pull-requests', params),

  get: (id: Uuid) => get<PullRequestResponse>(`/pull-requests/${id}`),

  /** By the #42 shown on GitHub, for deep links that carry a number and not an id. */
  lookup: (repositoryId: Uuid, number: number) =>
    get<PullRequestResponse>('/pull-requests/lookup', { repositoryId, number }),

  /** Metadata only - no `patch`, no `content`. See PullRequestFileResponse. */
  files: (id: Uuid) => get<PullRequestFileResponse[]>(`/pull-requests/${id}/files`),

  /** One file, with its diff and its full contents. */
  file: (id: Uuid, fileId: Uuid) =>
    get<PullRequestFileResponse>(`/pull-requests/${id}/files/${fileId}`),

  resync: (id: Uuid) => post<PullRequestResponse>(`/pull-requests/${id}/sync`),

  /** 202 and returns immediately; the analysis runs on a worker thread. */
  analyze: (id: Uuid) => post<AnalysisQueuedResponse>(`/pull-requests/${id}/analyze`),
};

/* --- Reviews and findings ------------------------------------------------ */

export interface ReviewFindingParams extends PageParams {
  category?: FindingCategory;
  severity?: Severity;
}

export const reviewsApi = {
  get: (id: Uuid) => get<CodeReviewResponse>(`/reviews/${id}`),

  findings: (id: Uuid, params: ReviewFindingParams = {}) =>
    get<PageResponse<ReviewFindingResponse>>(`/reviews/${id}/findings`, params),

  securityFindings: (id: Uuid) => get<SecurityFindingResponse[]>(`/reviews/${id}/security-findings`),

  /** 404 when the pull request has never been analysed - not an error, a state. */
  latestForPullRequest: (pullRequestId: Uuid) =>
    get<CodeReviewResponse>(`/reviews/pull-requests/${pullRequestId}/latest`),

  historyForPullRequest: (pullRequestId: Uuid) =>
    get<CodeReviewResponse[]>(`/reviews/pull-requests/${pullRequestId}`),

  listForRepository: (repositoryId: Uuid, params: PageParams = {}) =>
    get<PageResponse<CodeReviewResponse>>('/reviews', { repositoryId, ...params }),

  /** One finding, carrying the pull request and repository the paged list leaves out. */
  finding: (findingId: Uuid) => get<ReviewFindingResponse>(`/reviews/findings/${findingId}`),

  /** The one write on a review: a human's verdict on a finding. Needs write access. */
  updateFindingStatus: (findingId: Uuid, status: FindingStatus) =>
    patch<ReviewFindingResponse>(`/reviews/findings/${findingId}`, { status }),
};

/* --- Security ------------------------------------------------------------ */

export interface SecurityFindingParams extends PageParams {
  repositoryId?: Uuid;
  severity?: Severity;
  status?: FindingStatus;
  vulnerabilityType?: string;
}

export const securityApi = {
  list: (params: SecurityFindingParams = {}) =>
    get<PageResponse<SecurityFindingResponse>>('/security-findings', params),

  /** Open count per severity, over the same repositories `list` returns. */
  summary: () => get<CountByLabelResponse[]>('/security-findings/summary'),

  vulnerabilityTypes: () => get<string[]>('/security-findings/vulnerability-types'),
};

/* --- Analytics ----------------------------------------------------------- */

export const analyticsApi = {
  overview: () => get<AnalyticsOverviewResponse>('/analytics/overview'),
  repository: (id: Uuid) => get<RepositoryAnalyticsResponse>(`/analytics/repositories/${id}`),

  developer: (id: Uuid, period: MetricPeriod = 'WEEKLY') =>
    get<DeveloperAnalyticsResponse>(`/analytics/developers/${id}`, { period }),

  /** One row per developer for the most recent complete window. */
  team: (period: MetricPeriod = 'WEEKLY') =>
    get<DeveloperMetricResponse[]>('/analytics/team', { period }),
};

/* --- Webhooks, audit, demo ---------------------------------------------- */

export interface WebhookDeliveryParams extends PageParams {
  status?: WebhookEventStatus;
}

export const webhooksApi = {
  /** ADMIN only. */
  deliveries: (params: WebhookDeliveryParams = {}) =>
    get<PageResponse<WebhookEventResponse>>('/webhooks/deliveries', params),

  /** ADMIN only. Queue depth and worker state - shape deliberately open. */
  queue: () => get<DiagnosticMap>('/webhooks/queue'),
};

export interface AuditLogParams extends PageParams {
  action?: string;
  userId?: Uuid;
  /** ISO-8601 instant. Absolute, not relative - see AuditLogController. */
  since?: string;
}

export const auditApi = {
  /** ADMIN only. */
  list: (params: AuditLogParams = {}) => get<PageResponse<AuditLogResponse>>('/admin/audit-logs', params),

  /** The action names actually recorded, for the filter dropdown. */
  actions: () => get<string[]>('/admin/audit-logs/actions'),
};

export const demoApi = {
  /**
   * Fakes a GitHub delivery so the whole webhook path can be demonstrated without
   * GitHub: signature check, event row, queued job, analysis, findings.
   */
  simulateWebhook: (body: SimulateWebhookRequest) =>
    post<DiagnosticMap>('/demo/simulate-webhook', body),
};
