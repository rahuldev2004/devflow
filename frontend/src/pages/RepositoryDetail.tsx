import { useState } from 'react';
import type { ReactNode } from 'react';
import { Link, useNavigate, useParams } from 'react-router-dom';
import { useMutation, useQuery } from '@tanstack/react-query';

import { RoleGate, WriteGate } from '../auth/RoleGate';
import { Avatar } from '../components/ui/Avatar';
import { Badge } from '../components/ui/Badge';
import { Button } from '../components/ui/Button';
import { Card, CardBody, CardBodyFlush, CardHeader, SectionHeading } from '../components/ui/Card';
import { ScoreGrid } from '../components/ui/Score';
import { Tabs } from '../components/ui/Tabs';
import type { TabItem } from '../components/ui/Tabs';
import { EmptyState, LoadingPanel, QueryState, SkeletonRows } from '../components/ui/States';
import { useToast } from '../components/ui/useToast';
import { pullRequestsApi, repositoriesApi } from '../lib/api';
import { countOf, formatDateTime, formatRelative } from '../lib/format';
import { qk, queryClient } from '../lib/queryClient';
import { MEMBER_ROLE_TONE, VISIBILITY_TONE, languageLabel } from '../lib/scores';
import type { RepositoryResponse, Uuid } from '../types/api';

type Tab = 'overview' | 'pulls' | 'members';

const TABS: readonly TabItem<Tab>[] = [
  { value: 'overview', label: 'Overview' },
  { value: 'pulls', label: 'Pull requests' },
  { value: 'members', label: 'Members' },
];

/**
 * One repository, everything DevFlow knows about it.
 *
 * The id comes from the URL, which means it can be anything - a stale bookmark, a
 * hand-edited path. `QueryState` renders the 404 the backend returns rather than this
 * page guessing, so a deleted repository reads as "not found" and not as "empty".
 */
export function RepositoryDetail() {
  const { id } = useParams<{ id: string }>();
  const [tab, setTab] = useState<Tab>('overview');

  const repository = useQuery({
    queryKey: qk.repositories.detail(id ?? ''),
    queryFn: () => repositoriesApi.get(id ?? ''),
    enabled: Boolean(id),
  });

  if (!id) {
    return <EmptyState title="No repository" description="This link is missing a repository id." />;
  }

  return (
    <div className="space-y-6">
      <QueryState query={repository} skeleton={<LoadingPanel label="Loading repository…" />}>
        {(data) => (
          <>
            <Header repository={data} />

            <div className="border-b border-line">
              <Tabs tabs={TABS} value={tab} onChange={setTab} />
            </div>

            {tab === 'overview' ? <Overview repository={data} /> : null}
            {tab === 'pulls' ? <PullRequests repositoryId={data.id} /> : null}
            {tab === 'members' ? <Members repositoryId={data.id} /> : null}
          </>
        )}
      </QueryState>
    </div>
  );
}

function Header({ repository }: { repository: RepositoryResponse }) {
  return (
    <SectionHeading
      title={repository.fullName}
      subtitle={
        <span className="flex flex-wrap items-center gap-2">
          <Badge tone={VISIBILITY_TONE[repository.visibility]}>{repository.visibility}</Badge>
          {repository.primaryLanguage ? <span>{languageLabel(repository.primaryLanguage)}</span> : null}
          {repository.defaultBranch ? <span className="text-ink-3">{repository.defaultBranch}</span> : null}
          {repository.htmlUrl ? (
            <a
              href={repository.htmlUrl}
              target="_blank"
              // `noreferrer` as well as `noopener`: the target is GitHub here, but the
              // URL is stored data, and one of these is not enough on older engines.
              rel="noopener noreferrer"
              className="text-brand-bright transition-colors hover:text-ink"
            >
              View on GitHub
            </a>
          ) : null}
        </span>
      }
      actions={<Actions repository={repository} />}
    />
  );
}

/**
 * Sync, pause and disconnect.
 *
 * Gated by role rather than hidden after the fact: a VIEWER pressing Sync would get a
 * 403 toast, which teaches them the button is a lie. Disconnect is ADMIN-only and
 * deactivates - the analysis history survives, which is why it needs no confirmation
 * beyond the wording.
 */
function Actions({ repository }: { repository: RepositoryResponse }) {
  const toast = useToast();
  const navigate = useNavigate();

  const sync = useMutation({
    mutationFn: () => repositoriesApi.sync(repository.id),
    onSuccess: async (result) => {
      toast.success('Sync complete', `${countOf(result.pullRequestsSynced, 'pull request')} imported.`);
      await queryClient.invalidateQueries({ queryKey: qk.repositories.all });
      await queryClient.invalidateQueries({ queryKey: qk.pullRequests.all });
    },
    onError: (error) => toast.error(error, 'Sync failed'),
  });

  const toggle = useMutation({
    mutationFn: () =>
      repositoriesApi.updateSettings(repository.id, { analysisEnabled: !repository.analysisEnabled }),
    onSuccess: async (updated) => {
      toast.success(updated.analysisEnabled ? 'Analysis resumed' : 'Analysis paused');
      await queryClient.invalidateQueries({ queryKey: qk.repositories.all });
    },
    onError: (error) => toast.error(error, 'Could not change that setting'),
  });

  const disconnect = useMutation({
    mutationFn: () => repositoriesApi.disconnect(repository.id),
    onSuccess: async () => {
      toast.success(`Disconnected ${repository.fullName}`, 'Past reviews are still available.');
      await queryClient.invalidateQueries({ queryKey: qk.repositories.all });
      navigate('/repositories', { replace: true });
    },
    onError: (error) => toast.error(error, 'Could not disconnect'),
  });

  return (
    <WriteGate fallback={<span className="text-xs text-ink-3">Read-only access</span>}>
      <Button size="sm" loading={sync.isPending} onClick={() => sync.mutate()}>
        Sync
      </Button>
      <Button size="sm" loading={toggle.isPending} onClick={() => toggle.mutate()}>
        {repository.analysisEnabled ? 'Pause analysis' : 'Resume analysis'}
      </Button>
      <RoleGate allow={['ADMIN']}>
        <Button size="sm" variant="danger" loading={disconnect.isPending} onClick={() => disconnect.mutate()}>
          Disconnect
        </Button>
      </RoleGate>
    </WriteGate>
  );
}

function Overview({ repository }: { repository: RepositoryResponse }) {
  /**
   * The five scores, renamed on the way in.
   *
   * `RepositoryResponse.codeQualityScore` is `CodeReviewResponse.qualityScore` - the same
   * number under two names, and `ScoreGrid` reads the review's. Mapping here is what
   * keeps that drift in one place instead of in every score component.
   */
  const scores = {
    overallScore: repository.overallScore,
    qualityScore: repository.codeQualityScore,
    securityScore: repository.securityScore,
    performanceScore: repository.performanceScore,
    maintainabilityScore: repository.maintainabilityScore,
  };

  return (
    <div className="grid gap-4 xl:grid-cols-3">
      <Card className="xl:col-span-2">
        <CardHeader title="Scores" subtitle="Averaged across analysed pull requests" />
        <CardBody>
          <ScoreGrid review={scores} />
        </CardBody>
      </Card>

      <Card>
        <CardHeader title="Status" />
        <CardBody>
          {/* A `<dl>`, because `Row` renders `dt`/`dd` - those are only valid inside
              one, and a screen reader announces the pairing rather than six loose
              lines that happen to sit next to each other. */}
          <dl className="space-y-3 text-sm">
            <Row label="Webhook">
            {repository.webhookConnected ? (
              <span className="text-good">Connected</span>
            ) : (
              <WebhookAction repository={repository} />
            )}
          </Row>
          <Row label="Analysis">
            <span className={repository.analysisEnabled ? 'text-ink' : 'text-warn'}>
              {repository.analysisEnabled ? 'Enabled' : 'Paused'}
            </span>
          </Row>
          <Row label="Pull requests">
            <span className="text-ink">
              {repository.openPullRequests} open / {repository.totalPullRequests} total
            </span>
          </Row>
          <Row label="Open security findings">
            <span className={repository.openSecurityFindings > 0 ? 'text-bad' : 'text-ink'}>
              {repository.openSecurityFindings}
            </span>
          </Row>
          <Row label="Last analysed">
            <span className="text-ink" title={formatDateTime(repository.lastAnalyzedAt)}>
              {repository.lastAnalyzedAt ? formatRelative(repository.lastAnalyzedAt) : 'Never'}
            </span>
          </Row>
          <Row label="Last synced">
            <span className="text-ink" title={formatDateTime(repository.lastSyncedAt)}>
              {repository.lastSyncedAt ? formatRelative(repository.lastSyncedAt) : 'Never'}
            </span>
          </Row>
          </dl>
        </CardBody>
      </Card>
    </div>
  );
}

function Row({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="flex items-center justify-between gap-3">
      <dt className="text-ink-2">{label}</dt>
      <dd className="font-medium">{children}</dd>
    </div>
  );
}

/** Registering the webhook is a retry, not a setting - so it is a button, not a switch. */
function WebhookAction({ repository }: { repository: RepositoryResponse }) {
  const toast = useToast();
  const register = useMutation({
    mutationFn: () => repositoriesApi.registerWebhook(repository.id),
    onSuccess: async () => {
      toast.success('Webhook registered', 'New pull requests will be analysed automatically.');
      await queryClient.invalidateQueries({ queryKey: qk.repositories.all });
    },
    onError: (error) => toast.error(error, 'Could not register the webhook'),
  });

  return (
    <WriteGate fallback={<span className="text-warn">Not connected</span>}>
      <Button size="sm" loading={register.isPending} onClick={() => register.mutate()}>
        Register
      </Button>
    </WriteGate>
  );
}

function PullRequests({ repositoryId }: { repositoryId: Uuid }) {
  const params = { repositoryId, size: 20 };
  const pulls = useQuery({
    queryKey: qk.pullRequests.list(params),
    queryFn: () => pullRequestsApi.list(params),
  });

  return (
    <Card>
      <CardHeader title="Pull requests" subtitle="Newest first" />
      <CardBodyFlush>
        <QueryState query={pulls} skeleton={<SkeletonRows rows={6} className="p-4" />}>
          {(page) =>
            page.content.length === 0 ? (
              <EmptyState title="No pull requests" description="Sync this repository to import them." />
            ) : (
              <ul className="divide-y divide-line">
                {page.content.map((pull) => (
                  <li key={pull.id}>
                    <Link
                      to={`/pull-requests/${pull.id}`}
                      className="flex items-center gap-3 px-4 py-3 transition-colors hover:bg-raised"
                    >
                      <span className="w-12 shrink-0 text-xs text-ink-3">#{pull.number}</span>
                      <span className="min-w-0 flex-1 truncate text-sm text-ink">{pull.title}</span>
                      <span className="shrink-0 text-xs text-ink-3">{pull.state}</span>
                    </Link>
                  </li>
                ))}
              </ul>
            )
          }
        </QueryState>
      </CardBodyFlush>
    </Card>
  );
}

function Members({ repositoryId }: { repositoryId: Uuid }) {
  const members = useQuery({
    queryKey: qk.repositories.members(repositoryId),
    queryFn: () => repositoriesApi.members(repositoryId),
  });

  return (
    <Card>
      <CardHeader title="Members" subtitle="Who has access through DevFlow" />
      <CardBodyFlush>
        <QueryState query={members} skeleton={<SkeletonRows rows={4} className="p-4" />}>
          {(list) =>
            list.length === 0 ? (
              <EmptyState title="No members" description="Nobody has been added to this repository yet." />
            ) : (
              <ul className="divide-y divide-line">
                {list.map((member) => (
                  <li key={member.id} className="flex items-center gap-3 px-4 py-3">
                    <Avatar name={member.name} src={member.avatarUrl} />
                    <div className="min-w-0 flex-1">
                      <p className="truncate text-sm font-medium text-ink">{member.name}</p>
                      <p className="truncate text-xs text-ink-3">
                        {member.githubUsername ? `@${member.githubUsername}` : member.email}
                      </p>
                    </div>
                    <Badge tone={MEMBER_ROLE_TONE[member.role]}>{member.role}</Badge>
                  </li>
                ))}
              </ul>
            )
          }
        </QueryState>
      </CardBodyFlush>
    </Card>
  );
}
