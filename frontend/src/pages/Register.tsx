import { useState } from 'react';
import { Navigate } from 'react-router-dom';
import { useMutation } from '@tanstack/react-query';

import { useAuth } from '../auth/useAuth';
import { AuthShell, AuthSwitch } from '../components/layout/AuthShell';
import { Button } from '../components/ui/Button';
import { Field, FormError, Input } from '../components/ui/Field';

/**
 * The same rules the server enforces, checked here first.
 *
 * Mirrored deliberately from `RegisterRequest.java` rather than invented: a client rule
 * stricter than the server rejects an account the API would have accepted, and a looser
 * one spends a round trip to learn what the form already knew. The confirm field is the
 * one rule with no server counterpart, because the server only ever sees one password.
 */
const MIN_PASSWORD = 8;

interface Errors {
  name?: string;
  email?: string;
  password?: string;
  confirm?: string;
}

function validate(name: string, email: string, password: string, confirm: string): Errors {
  const errors: Errors = {};
  if (!name.trim()) {
    errors.name = 'Name is required';
  }
  if (!email.trim()) {
    errors.email = 'Email is required';
  } else if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email)) {
    errors.email = 'Email must be valid';
  }
  if (password.length < MIN_PASSWORD) {
    errors.password = `Password must be at least ${MIN_PASSWORD} characters`;
  }
  if (confirm !== password) {
    errors.confirm = 'Passwords do not match';
  }
  return errors;
}

export function Register() {
  const { register, status } = useAuth();
  const [name, setName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [confirm, setConfirm] = useState('');

  // Errors appear on submit, not on every keystroke: "Password must be at least 8
  // characters" while someone is typing their fourth character is a scolding, not help.
  const [errors, setErrors] = useState<Errors>({});

  const submit = useMutation({ mutationFn: () => register({ name: name.trim(), email: email.trim(), password }) });

  if (status === 'authenticated') {
    return <Navigate to="/dashboard" replace />;
  }

  return (
    <AuthShell
      title="Create an account"
      subtitle="Connect a repository and DevFlow reviews every pull request that opens on it."
      footer={<AuthSwitch prompt="Already have an account?" to="/login" action="Sign in" />}
    >
      <form
        className="space-y-4"
        noValidate
        onSubmit={(event) => {
          event.preventDefault();
          const found = validate(name, email, password, confirm);
          setErrors(found);
          if (Object.keys(found).length === 0) {
            submit.mutate();
          }
        }}
      >
        <FormError error={submit.error} />

        <Field label="Name" error={errors.name} required>
          {(props) => (
            <Input
              {...props}
              autoComplete="name"
              placeholder="Rahul Yadav"
              value={name}
              onChange={(event) => setName(event.target.value)}
            />
          )}
        </Field>

        <Field label="Email" error={errors.email} required>
          {(props) => (
            <Input
              {...props}
              type="email"
              autoComplete="email"
              placeholder="you@company.com"
              value={email}
              onChange={(event) => setEmail(event.target.value)}
            />
          )}
        </Field>

        <Field label="Password" error={errors.password} hint={`At least ${MIN_PASSWORD} characters`} required>
          {(props) => (
            <Input
              {...props}
              type="password"
              autoComplete="new-password"
              value={password}
              onChange={(event) => setPassword(event.target.value)}
            />
          )}
        </Field>

        <Field label="Confirm password" error={errors.confirm} required>
          {(props) => (
            <Input
              {...props}
              type="password"
              autoComplete="new-password"
              value={confirm}
              onChange={(event) => setConfirm(event.target.value)}
            />
          )}
        </Field>

        <Button type="submit" variant="primary" className="w-full" loading={submit.isPending}>
          Create account
        </Button>

        {/* Said here because the role decides how much of the app appears, and a new
            user who cannot see the audit log should know that is by design rather than
            broken. `AuthService` assigns DEVELOPER; ADMIN is granted, never claimed. */}
        <p className="text-xs text-ink-3">
          New accounts start as developers, which can connect repositories and run reviews. Only an
          administrator can change a role.
        </p>
      </form>
    </AuthShell>
  );
}
