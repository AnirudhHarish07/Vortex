import { Icon, ThemeToggle } from '../components/ui.jsx'

export default function HouseholdSignup() {
  return <div className="auth auth-stitch"><div className="auth-theme"><ThemeToggle/></div><div className="auth-card card">
    <div className="auth-head"><div className="brand-mark big"><Icon name="pulse" size={26}/></div><span className="eyebrow">Resident access</span><h1>Create household account</h1><p>Register your household to share medical and location details with local responders.</p></div>
    <div className="notice info">Household accounts are issued by a responder after they verify the emergency device and contact details. This prototype does not collect personal information or create an account on this screen.</div><div className="form"><a className="btn pri block" href="#/help">Need urgent help? Send a quick request</a><a className="btn block" href="#/">Return to sign in</a></div><div className="auth-foot">Ask your local LifeLine coordinator to register your household and issue your first password.</div>
  </div></div>
}
