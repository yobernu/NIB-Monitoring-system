import React, { useState } from 'react';
import { AlertTriangle, ArrowRight, Eye, EyeOff, Info, Lock, LogOut, ShieldCheck, User, ScanEye } from 'lucide-react';
import logo from '../assets/nib-official-logo.png';
import NibMark from './brand/NibMark';
import { Button, Card, Field, IconButton, Input } from './ui';
import { authApi, getErrorMessage } from '../api/client';
import { saveSession } from '../auth/session';

/** Maps a failed login to a safe, non-enumerating message. */
function loginErrorMessage(err) {
  const status = err?.response?.status;
  if (status === 429) {
    return getErrorMessage(err, 'Too many failed login attempts. Try again later.');
  }
  if (status === 401 || status === 403) {
    return getErrorMessage(err, 'Invalid username or password');
  }
  if (!err?.response) {
    return 'Unable to reach the authentication service. Please try again.';
  }
  return getErrorMessage(err, 'Sign-in failed. Please try again.');
}

const SECURITY_POINTS = [
  { icon: ShieldCheck, text: 'Role-based access control on every action' },
  { icon: ScanEye, text: 'Customer PII masked by default; every unmask is audited' },
  { icon: LogOut, text: 'Sessions are revoked on logout and password change' },
];

export default function LoginPage({ onLoginSuccess, notice = null }) {
  const [username, setUsername] = useState('');
  const [password, setPassword] = useState('');
  const [showPassword, setShowPassword] = useState(false);
  const [loading, setLoading] = useState(false);
  const [error, setError] = useState(null);

  const handleLogin = async (e) => {
    e.preventDefault();
    if (loading) return;
    if (!username.trim() || !password) {
      setError('Please provide both username and password.');
      return;
    }

    setError(null);
    setLoading(true);
    try {
      const res = await authApi.login(username.trim(), password);
      const profile = saveSession(res.data);
      setPassword('');
      if (onLoginSuccess) {
        onLoginSuccess(profile);
      }
    } catch (err) {
      setPassword('');
      setError(loginErrorMessage(err));
    } finally {
      setLoading(false);
    }
  };

  return (
    <div className="min-h-screen bg-canvas text-fg lg:grid lg:grid-cols-2">
      {/* Brand panel (desktop) */}
      <aside className="relative hidden lg:flex flex-col justify-between overflow-hidden bg-brand text-white p-12 xl:p-16">
        <div aria-hidden="true" className="pointer-events-none absolute -right-24 -top-24 h-80 w-80 rounded-full bg-accent/20" />
        <div aria-hidden="true" className="pointer-events-none absolute -left-16 bottom-10 h-56 w-56 rounded-full bg-accent/10" />

        {/* <div className="relative">
          <div className="inline-flex rounded-2xl bg-white p-2 shadow-pop">
            <img src={logo} alt="Nib International Bank" className="h-auto w-full" />
          </div>
        </div> */}

        <div className="relative">
          <div className="w-full rounded-2xl bg-white p-46 shadow-pop">
            <img 
              src={logo} 
              alt="Nib International Bank" 
              className="w-full h-auto object-contain" 
            />
          </div>
        </div>


        <div className="relative max-w-md">
          <p className="text-sm font-medium uppercase tracking-wider text-accent">Nib International Bank</p>
          <h2 className="mt-2 text-4xl font-semibold tracking-tight text-white">NOC Monitor</h2>
          <p className="mt-3 text-base text-white/80">
            Log monitoring and multi-hop transaction tracing for the bank&apos;s core banking and payment network.
          </p>
          <ul className="mt-8 space-y-4">
            {SECURITY_POINTS.map(({ icon: Icon, text }) => (
              <li key={text} className="flex items-start gap-3 text-sm text-white/90">
                <span className="mt-0.5 inline-flex h-7 w-7 shrink-0 items-center justify-center rounded-lg bg-white/10 text-accent">
                  <Icon className="w-4 h-4" aria-hidden="true" />
                </span>
                <span className="pt-1">{text}</span>
              </li>
            ))}
          </ul>
        </div>

        <p className="relative text-xs text-white/75">© Nib International Bank S.C. · Authorized personnel only</p>
      </aside>

      {/* Sign-in form */}
      <main className="flex min-h-screen items-center justify-center px-4 py-10 sm:px-6">
        <div className="w-full max-w-md">
          <div className="mb-6 flex items-center gap-3 lg:hidden">
            <NibMark className="h-10 w-10" />
            <div className="leading-tight">
              <p className="font-semibold text-fg">Nib Bank</p>
              <p className="text-sm text-muted">NOC Monitor</p>
            </div>
          </div>

          <Card padded={false} className="p-6 sm:p-8">
            <NibMark className="hidden lg:block h-10 w-10 mb-5" />
            <h1 className="text-2xl font-semibold tracking-tight text-fg">Sign in</h1>
            <p className="mt-1 text-sm text-muted">Use your Nib Bank staff credentials to access the monitoring console.</p>

            {notice && !error && (
              <div role="status" className="mt-5 flex items-start gap-2.5 rounded-xl border border-info/25 bg-info-soft px-3.5 py-3 text-sm text-info">
                <Info className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
                <span>{notice}</span>
              </div>
            )}

            {error && (
              <div role="alert" className="mt-5 flex items-start gap-2.5 rounded-xl border border-danger/25 bg-danger-soft px-3.5 py-3 text-sm text-danger">
                <AlertTriangle className="w-4 h-4 mt-0.5 shrink-0" aria-hidden="true" />
                <span>{error}</span>
              </div>
            )}

            <form onSubmit={handleLogin} className="mt-6 space-y-4">
              <Field label="Staff username" htmlFor="login-username">
                <div className="relative">
                  <User className="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 w-4 h-4 text-subtle" aria-hidden="true" />
                  <Input
                    id="login-username"
                    type="text"
                    required
                    maxLength={50}
                    value={username}
                    onChange={(e) => setUsername(e.target.value)}
                    placeholder="Enter staff username"
                    autoComplete="username"
                    autoCapitalize="none"
                    spellCheck={false}
                    className="h-11 pl-10"
                  />
                </div>
              </Field>

              <Field label="Password" htmlFor="login-password">
                <div className="relative">
                  <Lock className="pointer-events-none absolute left-3.5 top-1/2 -translate-y-1/2 w-4 h-4 text-subtle" aria-hidden="true" />
                  <Input
                    id="login-password"
                    type={showPassword ? 'text' : 'password'}
                    required
                    maxLength={128}
                    value={password}
                    onChange={(e) => setPassword(e.target.value)}
                    placeholder="Enter password"
                    autoComplete="current-password"
                    className="h-11 pl-10 pr-12"
                  />
                  <IconButton
                    icon={showPassword ? EyeOff : Eye}
                    label={showPassword ? 'Hide password' : 'Show password'}
                    aria-pressed={showPassword}
                    size="sm"
                    onClick={() => setShowPassword(!showPassword)}
                    className="absolute right-1.5 top-1/2 -translate-y-1/2"
                  />
                </div>
              </Field>

              <Button type="submit" size="lg" loading={loading} iconRight={ArrowRight} className="w-full mt-2">
                {loading ? 'Authenticating...' : 'Sign in to telemetry console'}
              </Button>
            </form>

            <p className="mt-6 flex items-start gap-2 border-t border-line pt-4 text-xs text-muted">
              <ShieldCheck className="w-4 h-4 shrink-0 text-success" aria-hidden="true" />
              <span>Authorized personnel only. Sign-ins and access to customer data are monitored and audited.</span>
            </p>
          </Card>
        </div>
      </main>
    </div>
  );
}
