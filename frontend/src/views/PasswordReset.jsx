import { Icon, ThemeToggle } from '../components/ui.jsx'

export default function PasswordReset() {
  return <div className="auth auth-stitch"><div className="auth-theme"><ThemeToggle/></div><div className="auth-card card"><div className="auth-head"><div className="brand-mark big"><Icon name="pulse" size={26}/></div><span className="eyebrow">Account recovery</span><h1>Reset password</h1><p>Recover access to your LifeLine account.</p></div><div className="notice info">To protect household and responder accounts, password resets are issued by your LifeLine coordinator after identity verification. Ask your coordinator to issue a temporary password, then sign in and choose a new one.</div><div className="form"><a className="btn pri block" href="#/">Return to sign in</a></div><div className="auth-foot"><span className="muted">If someone is in immediate danger, call 112.</span></div></div></div>
}
