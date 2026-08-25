/* ---------------------------------------------------------------------------
 * The DevFlow API contract, as TypeScript.
 *
 * Hand-mirrored from the DTOs in `com.devflow.dto` rather than generated from
 * the OpenAPI document, because generation needs a running backend and this file
 * has to exist before one is running.
 *
 * Two rules that come straight from the backend's configuration and explain most
 * of the shapes below:
 *
 *  1. `spring.jackson.default-property-inclusion: non_null` - a null field is
 *     *absent* from the JSON, not present as null. So anything nullable is
 *     declared optional (`score?: number`), never `score: number | null`.
 *     Writing it the other way round would type-check and then crash on the
 *     first unanalysed pull request.
 *
 *  2. Java enums serialise as their constant name. They are unions here rather
 *     than TypeScript `enum`s: a union compares directly against the string in
 *     the payload, needs no import at a value position, and disappears at
 *     runtime.
 * ------------------------------------------------------------------------- */

/** A v4 UUID in canonical form. */
export type Uuid = string;
/** ISO-8601 instant with offset, e.g. `2026-08-22T14:31:07.412Z`. */
export type IsoInstant = string;
/** ISO-8601 local date, e.g. `2026-08-22`. */
export type IsoDate = string;

/* --- Enums ---------------------------------------------------------------- */

export type Role = 'ADMIN' | 'DEVELOPER' | 'VIEWER';

export type MemberRole = 'OWNER' | 'MAINTAINER' | 'CONTRIBUTOR' | 'VIEWER';

export type Severity = 'CRITICAL' | 'HIGH' | 'MEDIUM' | 'LOW' | 'INFO';

export type FindingStatus = 'OPEN' | 'ACKNOWLEDGED' | 'RESOLVED' | 'FALSE_POSITIVE' | 'IGNORED';

export type FindingCategory = 'QUALITY' | 'SECURITY' | 'PERFORMANCE' | 'MAINTAINABILITY';

export type AnalysisStatus = 'PENDING' | 'IN_PROGRESS' | 'COMPLETED' | 'FAILED' | 'SKIPPED';

export type PullRequestState = 'OPEN' | 'DRAFT' | 'MERGED' | 'CLOSED';

export type RepositoryVisibility = 'PUBLIC' | 'PRIVATE' | 'INTERNAL';

export type ReviewTrigger = 'WEBHOOK' | 'MANUAL' | 'SCHEDULED' | 'DEMO';

export type AiVerdict = 'APPROVE' | 'COMMENT' | 'REQUEST_CHANGES';

export type MetricPeriod = 'DAILY' | 'WEEKLY' | 'MONTHLY';

export type FileChangeType =
  | 'ADDED'
  | 'MODIFIED'
  | 'REMOVED'
  | 'RENAMED'
  | 'COPIED'
  | 'CHANGED'
  | 'UNCHANGED';

export type WebhookEventStatus =
  | 'RECEIVED'
  | 'PROCESSING'
  | 'PROCESSED'
  | 'FAILED'
  | 'IGNORED'
  | 'REJECTED';

export type Language =
  | 'JAVA'
  | 'KOTLIN'
  | 'JAVASCRIPT'
  | 'TYPESCRIPT'
  | 'PYTHON'
  | 'GO'
  | 'RUBY'
  | 'PHP'
  | 'CSHARP'
  | 'CPP'
  | 'C'
  | 'RUST'
  | 'SWIFT'
  | 'SQL'
  | 'SHELL'
  | 'HTML'
  | 'CSS'
  | 'YAML'
  | 'JSON'
  | 'XML'
  | 'MARKDOWN'
  | 'OTHER';

/* --- Enum orderings ------------------------------------------------------
 * Severity and status filters have to render in a deliberate order, and
 * alphabetical is the wrong one: CRITICAL before HIGH before MEDIUM is the
 * order a reviewer reads in. Declared `as const` so the unions above and these
 * arrays cannot drift apart without a type error.
 * ----------------------------------------------------------------------- */

export const SEVERITIES = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW', 'INFO'] as const satisfies readonly Severity[];

export const FINDING_STATUSES = [
  'OPEN',
  'ACKNOWLEDGED',
  'RESOLVED',
  'FALSE_POSITIVE',
  'IGNORED',
] as const satisfies readonly FindingStatus[];

export const FINDING_CATEGORIES = [
  'QUALITY',
  'SECURITY',
  'PERFORMANCE',
  'MAINTAINABILITY',
] as const satisfies readonly FindingCategory[];

export const PULL_REQUEST_STATES = [
  'OPEN',
  'DRAFT',
  'MERGED',
  'CLOSED',
] as const satisfies readonly PullRequestState[];

export const METRIC_PERIODS = ['DAILY', 'WEEKLY', 'MONTHLY'] as const satisfies readonly MetricPeriod[];

export const ROLES = ['ADMIN', 'DEVELOPER', 'VIEWER'] as const satisfies readonly Role[];

/** Delivery outcomes, in the order one delivery moves through them. */
export const WEBHOOK_EVENT_STATUSES = [
  'RECEIVED',
  'PROCESSING',
  'PROCESSED',
  'FAILED',
  'IGNORED',
  'REJECTED',
] as const satisfies readonly WebhookEventStatus[];

/* --- Envelopes ------------------------------------------------------------ */

/** Mirrors `PageResponse<T>`: Spring's `Page` without the fields nobody uses. */
export interface PageResponse<T> {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  first: boolean;
  last: boolean;
}

/**
 * The body every failure carries, from `GlobalExceptionHandler` (`ErrorResponse`).
 *
 * `details` is present only on a validation failure, and holds one message per
 * rejected field - the messages from the bean-validation annotations, in no
 * particular order and without the field names attached. Good enough to show
 * under a form, not enough to highlight individual inputs.
 */
export interface ApiErrorBody {
  timestamp?: IsoInstant;
  status: number;
  error: string;
  message: string;
  path?: string;
  details?: string[];
}

/* --- Auth ---------------------------------------------------------------- */

export interface UserResponse {
  id: Uuid;
  name: string;
  email: string;
  role: Role;
  githubUsername?: string;
  avatarUrl?: string;
}

export interface AuthResponse {
  token: string;
  tokenType: string;
  user: UserResponse;
}

export interface RegisterRequest {
  name: string;
  email: string;
  password: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

export interface OAuthExchangeRequest {
  code: string;
}

/**
 * What the login screen and the demo banner read.
 *
 * `liveGitHub` / `liveAi` are false in demo mode, which is the default: the
 * backend is answering "no credentials are configured", so the UI can say so
 * instead of offering a GitHub button that cannot work.
 */
export interface AuthProvidersResponse {
  githubOAuthEnabled: boolean;
  githubAuthorizeUrl?: string;
  liveGitHub: boolean;
  liveAi: boolean;
}

/* --- Repositories -------------------------------------------------------- */

export interface RepositoryResponse {
  id: Uuid;
  name: string;
  fullName: string;
  owner: string;
  description?: string;
  htmlUrl?: string;
  defaultBranch?: string;
  primaryLanguage?: Language;
  visibility: RepositoryVisibility;
  starsCount: number;
  forksCount: number;
  openIssuesCount: number;
  analysisEnabled: boolean;
  webhookConnected: boolean;
  codeQualityScore?: number;
  securityScore?: number;
  performanceScore?: number;
  maintainabilityScore?: number;
  overallScore?: number;
  totalPullRequests: number;
  openPullRequests: number;
  totalFindings: number;
  openSecurityFindings: number;
  lastAnalyzedAt?: IsoInstant;
  lastSyncedAt?: IsoInstant;
  createdAt: IsoInstant;
}

/** A repository on GitHub that is not connected yet. */
export interface ConnectableRepositoryResponse {
  fullName: string;
  name: string;
  owner: string;
  description?: string;
  htmlUrl?: string;
  defaultBranch?: string;
  primaryLanguage?: Language;
  privateRepository: boolean;
  fork: boolean;
  starsCount: number;
  canRegisterWebhook: boolean;
  pushedAt?: IsoInstant;
}

export interface ConnectRepositoryRequest {
  fullName: string;
  createWebhook?: boolean;
  syncPullRequests?: boolean;
}

export interface UpdateRepositorySettingsRequest {
  analysisEnabled?: boolean;
}

export interface RepositoryMemberResponse {
  id: Uuid;
  userId: Uuid;
  name: string;
  email: string;
  avatarUrl?: string;
  githubUsername?: string;
  role: MemberRole;
  addedAt: IsoInstant;
}

export interface SyncResultResponse {
  repositoryFullName: string;
  pullRequestsSynced: number;
  syncedAt: IsoInstant;
}

/* --- Pull requests ------------------------------------------------------- */

export interface PullRequestResponse {
  id: Uuid;
  repositoryId: Uuid;
  repositoryFullName: string;
  number: number;
  title: string;
  description?: string;
  state: PullRequestState;
  htmlUrl?: string;
  authorLogin?: string;
  authorAvatarUrl?: string;
  headBranch?: string;
  baseBranch?: string;
  headSha?: string;
  additions: number;
  deletions: number;
  changedFilesCount: number;
  commitsCount: number;
  analysisStatus?: AnalysisStatus;
  qualityScore?: number;
  securityScore?: number;
  overallScore?: number;
  riskScore?: number;
  findingsCount: number;
  criticalFindingsCount: number;
  highFindingsCount: number;
  openedAt?: IsoInstant;
  mergedAt?: IsoInstant;
  closedAt?: IsoInstant;
  lastAnalyzedAt?: IsoInstant;
  updatedAt?: IsoInstant;
}

/**
 * One changed file.
 *
 * `patch` is the unified diff and `content` the full file after the change.
 * Both are absent from the list endpoint and present on the single-file one -
 * a 300-file pull request would otherwise ship megabytes to draw a table.
 */
export interface PullRequestFileResponse {
  id: Uuid;
  filePath: string;
  previousFilePath?: string;
  changeType: FileChangeType;
  language?: Language;
  additions: number;
  deletions: number;
  linesOfCode: number;
  analyzed: boolean;
  patch?: string;
  content?: string;
}

/** The 202 body from `POST /api/pull-requests/{id}/analyze`. */
export interface AnalysisQueuedResponse {
  pullRequestId: Uuid;
  repositoryFullName: string;
  pullRequestNumber: number;
  pending: boolean;
  analysisEngineInstalled: boolean;
  queuedAt: IsoInstant;
}

/* --- Reviews and findings ------------------------------------------------ */

export interface ReviewFindingResponse {
  id: Uuid;
  ruleId: string;
  category: FindingCategory;
  severity: Severity;
  status: FindingStatus;
  title: string;
  message: string;
  suggestion?: string;
  codeSnippet?: string;
  filePath?: string;
  startLine?: number;
  endLine?: number;
  confidence?: number;
  estimatedEffortMinutes?: number;
  aiExplanation?: string;
  aiSuggestedFix?: string;
  aiConfidence?: number;
  createdAt: IsoInstant;

  /**
   * Where the finding lives. Present only on `GET /reviews/findings/{id}` - the paged
   * list omits them, since it is always read from inside the pull request that owns it.
   */
  codeReviewId?: Uuid;
  pullRequestId?: Uuid;
  pullRequestNumber?: number;
  repositoryId?: Uuid;
  repositoryFullName?: string;
}

export interface SecurityFindingResponse {
  id: Uuid;
  ruleId: string;
  severity: Severity;
  status: FindingStatus;
  vulnerabilityType: string;
  title: string;
  description?: string;
  remediation?: string;
  cweId?: string;
  owaspCategory?: string;
  cvssScore?: number;
  filePath?: string;
  startLine?: number;
  endLine?: number;
  codeSnippet?: string;
  confidence?: number;
  aiExplanation?: string;
  repositoryId?: Uuid;
  repositoryFullName?: string;
  pullRequestId?: Uuid;
  pullRequestNumber?: number;
  createdAt: IsoInstant;
}

export interface AiReviewResponse {
  id: Uuid;
  provider: string;
  model?: string;
  summary?: string;
  verdict?: AiVerdict;
  confidence?: number;
  // Optional, not defaulted: these come straight off the entity through an
  // AttributeConverter, and `non_null` inclusion drops an empty one entirely.
  strengths?: string[];
  concerns?: string[];
  recommendations?: string[];
  latencyMs?: number;
  createdAt: IsoInstant;
}

/**
 * A completed (or failed, or still running) analysis.
 *
 * The three collections at the end are the difference between the list and the
 * detail response: absent when reviews are listed, populated for one review.
 */
export interface CodeReviewResponse {
  id: Uuid;
  pullRequestId: Uuid;
  pullRequestNumber: number;
  status: AnalysisStatus;
  triggerSource: ReviewTrigger;
  triggeredByName?: string;
  qualityScore?: number;
  securityScore?: number;
  performanceScore?: number;
  maintainabilityScore?: number;
  overallScore?: number;
  filesAnalyzed: number;
  linesAnalyzed: number;
  findingsCount: number;
  criticalCount: number;
  highCount: number;
  mediumCount: number;
  lowCount: number;
  infoCount: number;
  securityFindingsCount: number;
  summary?: string;
  errorMessage?: string;
  durationMs?: number;
  startedAt?: IsoInstant;
  completedAt?: IsoInstant;
  createdAt: IsoInstant;
  findings?: ReviewFindingResponse[];
  securityFindings?: SecurityFindingResponse[];
  aiReview?: AiReviewResponse;
}

export interface UpdateFindingStatusRequest {
  status: FindingStatus;
}

/* --- Analytics ----------------------------------------------------------- */

export interface CountByLabelResponse {
  label: string;
  count: number;
}

export interface TrendPointResponse {
  date: IsoDate;
  count: number;
}

export interface TopRuleResponse {
  ruleId: string;
  title: string;
  severity: Severity;
  count: number;
}

export interface VulnerabilityCountResponse {
  vulnerabilityType: string;
  owaspCategory?: string;
  count: number;
}

export interface ScorePointResponse {
  at: IsoInstant;
  overallScore?: number;
  qualityScore?: number;
  securityScore?: number;
}

export interface AnalyticsOverviewResponse {
  repositories: number;
  developers: number;
  pullRequests: number;
  openPullRequests: number;
  mergedPullRequests: number;
  reviewsCompleted: number;
  openFindings: number;
  openSecurityFindings: number;
  criticalSecurityFindings: number;
  avgOverallScore?: number;
  avgSecurityScore?: number;
  pullRequestsByState: CountByLabelResponse[];
  findingsBySeverity: CountByLabelResponse[];
  securityFindingsBySeverity: CountByLabelResponse[];
  topRules: TopRuleResponse[];
  topVulnerabilities: VulnerabilityCountResponse[];
  pullRequestsOpenedPerDay: TrendPointResponse[];
  avgMergeTimeHours?: number;
  avgAnalysisDurationMs?: number;
  windowDays: number;
  generatedAt: IsoInstant;
}

export interface RepositoryAnalyticsResponse {
  repositoryId: Uuid;
  fullName: string;
  overallScore?: number;
  qualityScore?: number;
  securityScore?: number;
  performanceScore?: number;
  maintainabilityScore?: number;
  pullRequests: number;
  openPullRequests: number;
  reviewsCompleted: number;
  openFindings: number;
  openSecurityFindings: number;
  criticalSecurityFindings: number;
  avgPullRequestScore?: number;
  openEffortMinutes: number;
  findingsByCategory: CountByLabelResponse[];
  scoreHistory: ScorePointResponse[];
  lastAnalyzedAt?: IsoInstant;
  generatedAt: IsoInstant;
}

/** One rolled-up window of one developer's activity, from `developer_metrics`. */
export interface DeveloperMetricResponse {
  id: Uuid;
  userId: Uuid;
  userName: string;
  avatarUrl?: string;
  periodType: MetricPeriod;
  periodStart: IsoDate;
  periodEnd: IsoDate;
  pullRequestsOpened: number;
  pullRequestsMerged: number;
  pullRequestsReviewed: number;
  linesAdded: number;
  linesDeleted: number;
  commitsCount: number;
  findingsIntroduced: number;
  findingsResolved: number;
  criticalFindings: number;
  securityFindings: number;
  avgQualityScore?: number;
  avgSecurityScore?: number;
  avgMergeTimeHours?: number;
  avgReviewTurnaroundHours?: number;
  productivityScore?: number;
}

/** One developer's page: the totals across the range, plus the windows behind them. */
export interface DeveloperAnalyticsResponse {
  userId: Uuid;
  userName: string;
  email: string;
  avatarUrl?: string;
  periodType: MetricPeriod;
  from: IsoDate;
  to: IsoDate;
  windows: DeveloperMetricResponse[];
  pullRequestsOpened: number;
  pullRequestsMerged: number;
  pullRequestsReviewed: number;
  linesAdded: number;
  linesDeleted: number;
  commitsCount: number;
  findingsIntroduced: number;
  findingsResolved: number;
  criticalFindings: number;
  securityFindings: number;
  avgQualityScore?: number;
  avgSecurityScore?: number;
  avgMergeTimeHours?: number;
  avgProductivityScore?: number;
  generatedAt: IsoInstant;
}

/* --- Webhooks, audit, demo ---------------------------------------------- */

export interface WebhookEventResponse {
  id: Uuid;
  deliveryId?: string;
  eventType: string;
  action?: string;
  repositoryFullName?: string;
  pullRequestNumber?: number;
  signatureValid: boolean;
  status: WebhookEventStatus;
  attempts: number;
  errorMessage?: string;
  receivedAt: IsoInstant;
  processedAt?: IsoInstant;
}

/**
 * One row of the audit trail.
 *
 * `actorEmail` is a string and not a user reference on purpose: on a failed login
 * it is the email somebody *claimed*, with no row behind it. See `AuditWriter`.
 */
export interface AuditLogResponse {
  id: Uuid;
  actorEmail?: string;
  action: string;
  entityType?: string;
  entityId?: string;
  description?: string;
  httpMethod?: string;
  path?: string;
  statusCode?: number;
  ipAddress?: string;
  success: boolean;
  createdAt: IsoInstant;
}

export interface SimulateWebhookRequest {
  repositoryFullName: string;
  pullRequestNumber?: number;
  action?: string;
}

/**
 * `POST /api/demo/simulate-webhook` and `GET /api/webhooks/queue` both answer with
 * an open map rather than a DTO - diagnostics whose shape is allowed to change.
 * Read defensively.
 */
export type DiagnosticMap = Record<string, unknown>;
