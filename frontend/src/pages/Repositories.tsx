import { useState } from 'react';
import { Link } from 'react-router-dom';
import { useMutation, useQuery } from '@tanstack/react-query';

import { Badge } from '../components/ui/Badge';
import { Button } from '../components/ui/Button';
import { Card, SectionHeading } from '../components/ui/Card';
import { Modal } from '../components/ui/Modal';
import { ScoreCell } from '../components/ui/Score';
import { EmptyState, QueryState, SkeletonCards, SkeletonRows } from '../components/ui/States';
import { useToast } from '../components/ui/useToast';
import { repositoriesApi } from '../lib/api';
import { countOf, formatRelative } from '../lib/format';
import { qk, queryClient } from '../lib/queryClient';
import { VISIBILITY_TONE, languageLabel } from '../lib/scores';
import type { ConnectableRepositoryResponse, RepositoryResponse } from '../types/api';

/**
 * One connected repository.
 *
 * The numbers chosen are the ones that answer "should I look at this today": open pull
 * requests, open security findings, and when it was last analysed. Stars and forks are
 * on the detail page - they are GitHub's metrics, not DevFlow's.
 */
function RepositoryCard({ repository }: { repository: RepositoryResponse }) {
  return (
    <Card className="transition-colors hover:border-line-strong">
      <Link to={`/repositories/${repository.id}`} className="block p-4">
        <div className="flex items-start justify-between gap-3">
          <div className="min-w-0">
            <p className="truncate text-sm font-semibold text-ink">{repository.name}</p>
            <p className="mt-0.5 truncate text-xs text-ink-3">{repository.owner}</p>
          </div>
          <ScoreCell score={repository.overallScore} />
        </div>

        <p className="mt-3 line-clamp-2 min-h-8 text-xs leading-relaxed text-ink-2">
          {repository.description ?? 'No description.'}
        </p>

        <div className="mt-3 flex flex-wrap items-center gap-1.5">
          <Badge tone={VISIBILITY_TONE[repository.visibility]}>{repository.visibility}</Badge>
          {repository.primaryLanguage ? (
            <span className="text-xs text-ink-3">{languageLabel(repository.primaryLanguage)}</span>
          ) : null}
          {/* Said only when it is off. A row of green "connected" badges trains the
              reader to skip the one place the word matters. */}
          {repository.webhookConnected ? null : (
            <span className="text-xs text-warn">No webhook</span>
          )}
          {repository.analysisEnabled ? null : <span className="text-xs text-ink-3">Analysis paused</span>}
        </div>

        <dl className="mt-4 grid grid-cols-3 gap-2 border-t border-line pt-3 text-xs">
          <Stat label="Open PRs" value={repository.openPullRequests} />
          <Stat label="Findings" value={repository.totalFindings} />
          <Stat label="Security" value={repository.openSecurityFindings} tone={repository.openSecurityFindings > 0} />
        </dl>

        <p className="mt-3 text-[11px] text-ink-3">
          {repository.lastAnalyzedAt
            ? `Analysed ${formatRelative(repository.lastAnalyzedAt)}`
            : 'Never analysed'}
        </p>
      </Link>
    </Card>
  );
}

function Stat({ label, value, tone = false }: { label: string; value: number; tone?: boolean }) {
  return (
    <div>
      <dt className="text-ink-3">{label}</dt>
      <dd className={tone ? 'mt-0.5 font-semibold text-bad' : 'mt-0.5 font-semibold text-ink'}>{value}</dd>
    </div>
  );
}

/**
 * Pick something to connect.
 *
 * The list comes from `/repositories/connectable`, which is GitHub's list minus what is
 * already connected - so nothing here can be connected twice. In demo mode the same
 * endpoint is answered by the mock client, which is why this screen needs no separate
 * "demo" branch.
 */
function ConnectDialog({ open, onClose }: { open: boolean; onClose: () => void }) {
  const toast = useToast();

  const connectable = useQuery({
    queryKey: qk.repositories.connectable(),
    queryFn: repositoriesApi.connectable,
    // Only while the dialog is open: this call reaches GitHub, and prefetching it on a
    // page the user may never open spends someone's rate limit for nothing.
    enabled: open,
  });

  const connect = useMutation({
    mutationFn: (fullName: string) =>
      repositoriesApi.connect({ fullName, createWebhook: true, syncPullRequests: true }),
    onSuccess: async (repository) => {
      toast.success(`Connected ${repository.fullName}`, 'Open pull requests are importing now.');
      await Promise.all([
        queryClient.invalidateQueries({ queryKey: qk.repositories.all }),
        queryClient.invalidateQueries({ queryKey: qk.analytics.all }),
      ]);
      onClose();
    },
    onError: (error) => toast.error(error, 'Could not connect that repository'),
  });

  return (
    <Modal
      open={open}
      onClose={onClose}
      title="Connect a repository"
      description="DevFlow registers a webhook and imports the open pull requests."
      size="lg"
      footer={
        <Button onClick={onClose} disabled={connect.isPending}>
          Cancel
        </Button>
      }
    >
      <QueryState query={connectable} skeleton={<SkeletonRows rows={5} />}>
        {(available) =>
          available.length === 0 ? (
            <EmptyState
              title="Nothing left to connect"
              description="Every repository DevFlow can see is already connected."
            />
          ) : (
            <ul className="-mx-2 max-h-96 divide-y divide-line overflow-y-auto">
              {available.map((candidate) => (
                <ConnectableRow
                  key={candidate.fullName}
                  candidate={candidate}
                  // Only the row being connected shows a spinner. Disabling the whole
                  // list would be honest too, but the reader cannot tell which one they
                  // pressed once every button is grey.
                  busy={connect.isPending && connect.variables === candidate.fullName}
                  disabled={connect.isPending}
                  onConnect={() => connect.mutate(candidate.fullName)}
                />
              ))}
            </ul>
          )
        }
      </QueryState>
    </Modal>
  );
}

function ConnectableRow({
  candidate,
  busy,
  disabled,
  onConnect,
}: {
  candidate: ConnectableRepositoryResponse;
  busy: boolean;
  disabled: boolean;
  onConnect: () => void;
}) {
  return (
    <li className="flex items-center gap-3 px-2 py-2.5">
      <div className="min-w-0 flex-1">
        <p className="truncate text-sm font-medium text-ink">
          {candidate.fullName}
          {candidate.fork ? <span className="ml-2 text-xs font-normal text-ink-3">fork</span> : null}
        </p>
        <p className="truncate text-xs text-ink-3">
          {candidate.description ?? candidate.defaultBranch ?? 'No description.'}
        </p>
      </div>

      {candidate.privateRepository ? <Badge tone={VISIBILITY_TONE.PRIVATE}>PRIVATE</Badge> : null}

      {/* Stated before the attempt, not after it fails. Registering a webhook needs
          admin rights on the repository, which a read-only token does not have. */}
      {candidate.canRegisterWebhook ? null : (
        <span className="text-xs text-warn" title="DevFlow will import pull requests but cannot watch for new ones.">
          No webhook access
        </span>
      )}

      <Button size="sm" variant="primary" loading={busy} disabled={disabled} onClick={onConnect}>
        Connect
      </Button>
    </li>
  );
}

export function Repositories() {
  const [connecting, setConnecting] = useState(false);
  const repositories = useQuery({ queryKey: qk.repositories.list(), queryFn: repositoriesApi.list });

  return (
    <div className="space-y-6">
      <SectionHeading
        title="Repositories"
        subtitle={
          repositories.data
            ? `${countOf(repositories.data.length, 'repository', 'repositories')} connected`
            : 'Connected to DevFlow'
        }
        actions={
          <Button variant="primary" onClick={() => setConnecting(true)}>
            Connect repository
          </Button>
        }
      />

      <QueryState query={repositories} skeleton={<SkeletonCards count={6} />}>
        {(list) =>
          list.length === 0 ? (
            <EmptyState
              title="No repositories yet"
              description="Connect one and DevFlow reviews every pull request that opens on it."
              action={
                <Button variant="primary" onClick={() => setConnecting(true)}>
                  Connect repository
                </Button>
              }
            />
          ) : (
            <div className="grid gap-3 sm:grid-cols-2 xl:grid-cols-3">
              {list.map((repository) => (
                <RepositoryCard key={repository.id} repository={repository} />
              ))}
            </div>
          )
        }
      </QueryState>

      <ConnectDialog open={connecting} onClose={() => setConnecting(false)} />
    </div>
  );
}
