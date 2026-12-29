"use client";

import { useState } from "react";
import { missingConfig, supabase } from "@/lib/supabase";
import { Icon } from "./parts";

/**
 * Shown when the deployment has no Supabase settings.
 *
 * Named on screen rather than left in a build log: whoever opens this page is
 * the person who can go and set them, and "it is blank" is not a diagnosis.
 */
export function NotConfigured() {
  return (
    <main className="login">
      <h1>Almost there</h1>
      <p className="lead">
        This deployment has no Supabase settings, so there is nothing for it to read.
      </p>
      <div className="error">
        <Icon name="triangle-alert" />
        <span>Missing: {missingConfig.join(" and ")}</span>
      </div>
      <p className="lead">
        Add them in the Vercel project under <strong>Settings → Environment Variables</strong>, tick
        every environment (Production, Preview and Development), then redeploy. Both values are on
        the Supabase project&rsquo;s <strong>Settings → API</strong> page. Use the <strong>anon</strong>{" "}
        key, never <code>service_role</code>.
      </p>
    </main>
  );
}

/* -- login --------------------------------------------------------------- */

export function Login() {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);

  async function submit(e: React.FormEvent) {
    e.preventDefault();
    setBusy(true);
    setError(null);
    const { error } = await supabase.auth.signInWithPassword({ email, password });
    if (error) setError(error.message);
    setBusy(false);
  }

  return (
    <main className="login">
      <h1><img src="/icon.svg" alt="" width={40} height={40} />TaskMind</h1>
      <p className="lead">Sign in with the same account your phone is paired to.</p>
      <form onSubmit={submit}>
        <label className="field">
          <span>Email</span>
          <input type="email" value={email} onChange={(e) => setEmail(e.target.value)} required autoComplete="username" />
        </label>
        <label className="field">
          <span>Password</span>
          <input
            type="password"
            value={password}
            onChange={(e) => setPassword(e.target.value)}
            required
            autoComplete="current-password"
          />
        </label>
        <button className="btn strong wide" type="submit" disabled={busy}>
          {busy ? "Signing in…" : "Sign in"}
        </button>
        {error && <div className="error" role="alert"><Icon name="triangle-alert" /><span>{error}</span></div>}
      </form>
    </main>
  );
}
