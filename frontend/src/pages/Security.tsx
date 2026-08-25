import { useState } from 'react';
import type { ReactNode } from 'react';
import { Link } from 'react-router-dom';
import { useQuery } from '@tanstack/react-query';

import { FindingStatusBadge, SeverityBadge } from '../components/ui/Badge';
import { Card, CardBodyFlush, SectionHeading, StatCard } from '../components/ui/Card';
import { CodeBlock, InlineCode } from '../components/ui/Code';
import { FilterSelect } from '../components/ui/Field';
import { Pagination } from '../components/ui/Pagination';
import { QueryState, SkeletonCards, SkeletonRows } from '../components/ui/States';
import { TBody, TD, TH, THead, TR, Table, TableEmpty } from '../components/ui/Table';
import { repositoriesApi, securityApi } from '../lib/api';
import type { SecurityFindingParams } from '../lib/api';
import { DASH, formatRelative, humanizeEnum } from '../lib/format';
import { qk } from '../lib/queryClient';
import { SEVERITY_TONE, countFor } from '../lib/scores';
import {
  FINDING_STATUSES,
  SEVERITIES,
  type FindingStatus,
  type SecurityFindingResponse,
  type Severity,
  type Uuid,
} from '../types/api';

const PAGE_SIZE = 20;

/**
 * Every vulnerability across every repository the reader can see.
 *
 * Its own page rather than a tab of a review, because a vulnerability outlives the run
 * that found it - the backend resource is split for the same reason. Ordering is fixed
 * worst-first by the API and is deliberately not a control here.
 */
export function Security() {
  const [severity, setSeverity] = useState<Severity | undefined>();
  // Defaults to OPEN even though the API treats "no status" as all of them. The tiles
  // above count open findings, and a table that silently included resolved rows would
  // disagree with the number the reader just read.
  const [status, setStatus] = useState<FindingStatus | undefined>('OPEN');
  const [vulnerabilityType, setVulnerabilityType] = useState<string | undefined>();
  const [repositoryId, setRepositoryId] = useState<Uuid | undefined>();
  const [page, setPage] = useState(0);
  // One open at a time. Several expanded rows at once turns the table into a document
  // and loses the comparison the list exists for.
  const [openId, setOpenId] = useState<Uuid | null>(null);

  const params: SecurityFindingParams = {
    severity,
    status,
    vulnerabilityType,
    repositoryId,
    page,
    size: PAGE_SIZE,
  };

  const findings = useQuery({
    queryKey: qk.security.list(params),
    queryFn: () => securityApi.list(params),
  });

  const filter = <T,>(set: (value: T) => void) => (value: T) => {
    set(value);
    setPage(0);
  };

  return (
    <div className="space-y-5">
      <SectionHeading
        title="Security"
        subtitle="Open vulnerabilities, worst first"
      />

      <Summary />

      {/* One row, above the table. Four filters that combine, which is what the API
          does with them - none of them is a mode. */}
      <div className="flex flex-wrap items-center gap-2">
        <FilterSelect
          label="Severity"
          allLabel="All severities"
          value={severity}
          onChange={filter(setSeverity)}
          options={SEVERITIES}
          format={humanizeEnum}
        />
        <FilterSelect
          label="Status"
          allLabel="All statuses"
          value={status}
          onChange={filter(setStatus)}
          options={FINDING_STATUSES}
          format={humanizeEnum}
        />
        <TypeFilter value={vulnerabilityType} onChange={filter(setVulnerabilityType)} />
        <RepositoryFilter value={repositoryId} onChange={filter(setRepositoryId)} />
      </div>

      <Card>
        <CardBodyFlush>
          <QueryState query={findings} skeleton={<SkeletonRows rows={8} className="p-4" />}>
            {(result) => (
              <Table>
                <THead>
                  <TR>
                    <TH>Vulnerability</TH>
                    <TH>Where</TH>
                    <TH>Severity</TH>
                    <TH align="right">CVSS</TH>
                    <TH>Status</TH>
                    <TH align="right">Found</TH>
                  </TR>
                </THead>
                <TBody>
                  {result.content.length === 0 ? (
                    <TableEmpty colSpan={6}>
                      {status === 'OPEN'
                        ? 'No open vulnerabilities. Widen the status filter to see resolved ones.'
                        : 'No vulnerabilities match these filters.'}
                    </TableEmpty>
                  ) : (
                    result.content.map((finding) => (
                      <FindingRow
                        key={finding.id}
                        finding={finding}
                        open={openId === finding.id}
                        onToggle={() =>
                          setOpenId((current) => (current === finding.id ? null : finding.id))
                        }
                      />
                    ))
                  )}
                </TBody>
              </Table>
            )}
          </QueryState>
        </CardBodyFlush>
      </Card>

      {findings.data ? (
        <Pagination meta={findings.data} onPage={setPage} unit="vulnerabilities" />
      ) : null}
    </div>
  );
}

/**
 * Open count per severity.
 *
 * Tiles rather than a chart: five ordered numbers are read as numbers, and a bar chart of
 * five bars spends a plot area to say what the digits already say. Only CRITICAL and HIGH
 * wear a colour - if every tile is coloured, none of them is a warning.
 */
function Summary() {
  const summary = useQuery({ queryKey: qk.security.summary(), queryFn: securityApi.summary });

  return (
    <QueryState query={summary} skeleton={<SkeletonCards count={5} />}>
      {(rows) => (
        <div className="grid gap-3 sm:grid-cols-3 xl:grid-cols-5">
          {SEVERITIES.map((severity) => {
            const count = countFor(rows, severity);
            return (
              <StatCard
                key={severity}
                label={humanizeEnum(severity)}
                value={count}
                accent={
                  count > 0 && (severity === 'CRITICAL' || severity === 'HIGH')
                    ? SEVERITY_TONE[severity].text
                    : undefined
                }
              />
            );
          })}
        </div>
      )}
    </QueryState>
  );
}

/**
 * Filter by vulnerability type.
 *
 * The options come from the API rather than a constant, because the list is whatever the
 * rule catalog currently produces - hardcoding it here would quietly drop a type the day
 * somebody adds a rule.
 */
function TypeFilter({
  value,
  onChange,
}: {
  value: string | undefined;
  onChange: (value: string | undefined) => void;
}) {
  const types = useQuery({
    queryKey: qk.security.vulnerabilityTypes(),
    queryFn: securityApi.vulnerabilityTypes,
  });
  const list = types.data ?? [];

  if (list.length < 2) {
    return null;
  }

  return (
    <FilterSelect
      label="Type"
      allLabel="All types"
      value={value}
      onChange={onChange}
      options={list}
      format={humanizeEnum}
    />
  );
}

function RepositoryFilter({
  value,
  onChange,
}: {
  value: Uuid | undefined;
  onChange: (value: Uuid | undefined) => void;
}) {
  const repositories = useQuery({ queryKey: qk.repositories.list(), queryFn: repositoriesApi.list });
  const list = repositories.data ?? [];

  if (list.length < 2) {
    return null;
  }

  const names = new Map(list.map((repository) => [repository.id, repository.fullName]));

  return (
    <FilterSelect
      label="Repository"
      allLabel="All repositories"
      value={value}
      onChange={onChange}
      options={list.map((repository) => repository.id)}
      format={(id) => names.get(id) ?? id}
    />
  );
}

/**
 * One vulnerability, with everything about it one click below it.
 *
 * Two rows rather than a link to a detail page: a security finding has no page of its
 * own, and the text worth reading - the remediation - is two sentences. Sending the
 * reader somewhere else and back for that loses their place in the list.
 */
function FindingRow({
  finding,
  open,
  onToggle,
}: {
  finding: SecurityFindingResponse;
  open: boolean;
  onToggle: () => void;
}) {
  return (
    <>
      <TR>
        <TD>
          {/* The disclosure is the title, not the row. The Where cell holds a link, and
              a row-wide click handler would swallow it. */}
          <button
            type="button"
            aria-expanded={open}
            onClick={onToggle}
            className="block w-full text-left"
          >
            <span className="block text-sm font-medium text-ink transition-colors hover:text-brand-bright">
              {finding.title}
            </span>
            <span className="block text-xs text-ink-3">
              {humanizeEnum(finding.vulnerabilityType)}
              {finding.cweId ? ` · ${finding.cweId}` : ''}
            </span>
          </button>
        </TD>
        <TD className="text-xs">
          {finding.pullRequestId ? (
            <Link
              to={`/pull-requests/${finding.pullRequestId}`}
              className="text-brand-bright transition-colors hover:text-ink"
            >
              {finding.repositoryFullName ?? 'Pull request'}
              {finding.pullRequestNumber == null ? '' : ` #${finding.pullRequestNumber}`}
            </Link>
          ) : (
            <span>{finding.repositoryFullName ?? DASH}</span>
          )}
        </TD>
        <TD>
          <SeverityBadge severity={finding.severity} />
        </TD>
        <TD align="right" className="text-sm tabular-nums">
          {finding.cvssScore == null ? DASH : finding.cvssScore.toFixed(1)}
        </TD>
        <TD>
          <FindingStatusBadge status={finding.status} />
        </TD>
        <TD align="right" className="text-xs whitespace-nowrap">
          {formatRelative(finding.createdAt)}
        </TD>
      </TR>

      {open ? (
        <TR>
          <TD colSpan={6} className="bg-canvas">
            <Details finding={finding} />
          </TD>
        </TR>
      ) : null}
    </>
  );
}

/** Everything the table has no column for. */
function Details({ finding }: { finding: SecurityFindingResponse }) {
  const cwe = cweUrl(finding.cweId);

  return (
    <div className="space-y-4 py-1">
      {finding.description ? (
        <Block title="What it is">{finding.description}</Block>
      ) : null}

      {/* First, and its own colour. This is the only text on the page that tells the
          reader what to actually do. */}
      {finding.remediation ? (
        <div className="rounded-lg border border-good/30 bg-good/5 p-3">
          <p className="text-xs font-semibold tracking-wide text-good uppercase">How to fix it</p>
          <p className="mt-1.5 text-sm leading-relaxed text-ink-2">{finding.remediation}</p>
        </div>
      ) : null}

      {finding.aiExplanation ? <Block title="AI notes">{finding.aiExplanation}</Block> : null}

      {finding.codeSnippet ? (
        <CodeBlock
          code={finding.codeSnippet}
          firstLine={finding.startLine ?? 1}
          highlightFrom={finding.startLine}
          highlightTo={finding.endLine}
          maxHeight="18rem"
        />
      ) : null}

      <p className="flex flex-wrap items-center gap-3 text-xs text-ink-3">
        <span>
          Rule <InlineCode>{finding.ruleId}</InlineCode>
        </span>
        {finding.owaspCategory ? <span>{finding.owaspCategory}</span> : null}
        {finding.filePath ? (
          <span className="font-mono break-all" title={finding.filePath}>
            {finding.filePath}
            {finding.startLine == null ? '' : `:${finding.startLine}`}
          </span>
        ) : null}
        {cwe ? (
          <a
            href={cwe}
            target="_blank"
            rel="noopener noreferrer"
            className="text-brand-bright transition-colors hover:text-ink"
          >
            {finding.cweId} on MITRE
          </a>
        ) : null}
      </p>
    </div>
  );
}

function Block({ title, children }: { title: string; children: ReactNode }) {
  return (
    <div>
      <p className="text-xs font-semibold tracking-wide text-ink-3 uppercase">{title}</p>
      <p className="mt-1.5 text-sm leading-relaxed text-ink-2">{children}</p>
    </div>
  );
}

/**
 * A MITRE link, or nothing.
 *
 * Built from the digits alone, and only when the whole id matches `CWE-<digits>`. The
 * value is stored data reaching an `href`, and interpolating it unchecked is how a
 * `javascript:` URL ends up one click away.
 */
function cweUrl(cweId?: string): string | undefined {
  const match = /^CWE-(\d+)$/.exec(cweId ?? '');
  return match ? `https://cwe.mitre.org/data/definitions/${match[1]}.html` : undefined;
}
