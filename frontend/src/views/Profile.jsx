import { useState } from 'react'
import { ThemeToggle } from '../components/ui.jsx'

export default function Profile({ user, onLogout }) {
  const [confirm, setConfirm] = useState(false)
  return <div className="view"><div className="section-h"><div><div className="eyebrow">Account & security</div><h1>Admin profile</h1><div className="sub">Your active command-centre identity and session controls.</div></div></div>
    <div className="profile-grid"><div className="card profile-hero"><div className="profile-avatar">{(user.name||user.role).slice(0,2).toUpperCase()}</div><div><h2>{user.name||user.username}</h2><span className="pill monitor">{String(user.role).replace('_',' ')}</span></div><p className="muted">Signed in to the Viora Emergency Response Command Centre.</p></div>
    <div className="card pad"><h3 className="form-title">Account details</h3><dl className="kv"><dt>Username</dt><dd>{user.name||user.username}</dd><dt>Access role</dt><dd>{String(user.role).replace('_',' ')}</dd><dt>Session</dt><dd>Active</dd></dl><div className="profile-setting"><div><b>Appearance</b><div className="muted small">Switch between light and dark display.</div></div><ThemeToggle/></div><button type="button" className="btn" onClick={()=>setConfirm(true)}>Sign out</button></div></div>
    {confirm&&<div className="modal-back"><div className="modal"><div className="card-h"><h3>Confirm logout</h3><button className="btn small" onClick={()=>setConfirm(false)}>Cancel</button></div><div className="modal-body"><p>End your current responder session?</p><div className="row end" style={{marginTop:16}}><button className="btn" onClick={()=>setConfirm(false)}>Stay signed in</button><button className="btn pri" onClick={onLogout}>Sign out</button></div></div></div></div>}
  </div>
}
