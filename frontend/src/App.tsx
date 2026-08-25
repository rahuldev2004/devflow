import { Route, Routes } from 'react-router-dom';

import { AppShell } from './components/layout/AppShell';
import { ProtectedRoute } from './auth/ProtectedRoute';
import { Analytics } from './pages/Analytics';
import { AuditLog } from './pages/AuditLog';
import { CodeReviews } from './pages/CodeReviews';
import { Dashboard } from './pages/Dashboard';
import { FindingDetail } from './pages/FindingDetail';
import { Landing } from './pages/Landing';
import { Login } from './pages/Login';
import { NotFound } from './pages/NotFound';
import { OAuthCallback } from './pages/OAuthCallback';
import { PullRequestDetail } from './pages/PullRequestDetail';
import { PullRequests } from './pages/PullRequests';
import { Register } from './pages/Register';
import { Repositories } from './pages/Repositories';
import { RepositoryDetail } from './pages/RepositoryDetail';
import { Security } from './pages/Security';
import { Settings } from './pages/Settings';
import { Team } from './pages/Team';

/**
 * Every URL in the app.
 *
 * Three groups: public pages with no chrome, signed-in pages inside {@link AppShell},
 * and the admin branch, which is gated *outside* the shell on purpose - the 403 panel
 * `ProtectedRoute` renders is a full-screen layout, and nesting it inside the shell's
 * main column would stack two page frames.
 *
 * Not lazy-loaded. The whole client is a few hundred kilobytes and every route here is
 * one a signed-in user reaches within a minute; a `Suspense` flash per navigation buys
 * nothing on a bundle this size.
 */
export function App() {
  return (
    <Routes>
      {/* Public. Login and Register bounce an already-signed-in visitor themselves. */}
      <Route path="/" element={<Landing />} />
      <Route path="/login" element={<Login />} />
      <Route path="/register" element={<Register />} />
      <Route path="/oauth/callback" element={<OAuthCallback />} />

      <Route element={<ProtectedRoute />}>
        <Route element={<AppShell />}>
          <Route path="/dashboard" element={<Dashboard />} />

          <Route path="/repositories" element={<Repositories />} />
          <Route path="/repositories/:id" element={<RepositoryDetail />} />

          <Route path="/pull-requests" element={<PullRequests />} />
          <Route path="/pull-requests/:id" element={<PullRequestDetail />} />

          <Route path="/reviews" element={<CodeReviews />} />
          {/* A finding is addressed by its own id rather than by review-plus-index, so
              a link to one survives a re-analysis that reorders the list. */}
          <Route path="/reviews/findings/:id" element={<FindingDetail />} />

          <Route path="/security" element={<Security />} />
          <Route path="/analytics" element={<Analytics />} />
          <Route path="/team" element={<Team />} />
          <Route path="/settings" element={<Settings />} />
        </Route>
      </Route>

      <Route element={<ProtectedRoute roles={['ADMIN']} />}>
        <Route element={<AppShell />}>
          <Route path="/audit" element={<AuditLog />} />
        </Route>
      </Route>

      <Route path="*" element={<NotFound />} />
    </Routes>
  );
}
