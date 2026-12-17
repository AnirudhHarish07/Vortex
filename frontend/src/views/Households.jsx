import { useCallback, useState } from 'react'
import HouseholdForm from '../components/HouseholdForm.jsx'
import { Modal, Notice } from '../components/ui.jsx'
import { api } from '../lib/api.js'
import { ago, tempPassword } from '../lib/format.js'

export default function Households({ households, query, refresh }) {
  const [editing, setEditing] = useState(null) // { household, isNew }
  const [issued, setIssued] = useState(null) // { box_id, password }
  const [error, setError] = useState('')
  const close = useCallback(() => setEditing(null), [])
  const closeIssued = useCallback(() => setIssued(null), [])

  const rows = households.filter((h) => !query || [h.box_id, h.address, h.landmark, h.dependency].some((v) => v && v.toLowerCase().includes(query)))

  async function save(values) {
    const { household, isNew } = editing
    if (isNew && households.some((h) => h.box_id === values.box_id && h.verified !== false)) {
      throw new Error(`${values.box_id} is already registered. Use Edit on that household instead.`)
    }
    if (isNew || !household.verified) {
      // Registering also verifies a quick-help record; that record has no password yet.
      const password = tempPassword()
      await api.registerHousehold({ ...values, password })
      setIssued({ box_id: values.box_id, password })
    } else {
      const { box_id, ...rest } = values
      await api.patchHousehold(box_id, rest)
    }
    setEditing(null)
    refresh()
  }

  async function resetPassword(h) {
    if (!window.confirm(`Issue a new temporary password for ${h.box_id}? The family's current password will stop working.`)) return
    setError('')
    const password = tempPassword()
    try {
      await api.registerHousehold({ box_id: h.box_id, consent: true, password })
      setIssued({ box_id: h.box_id, password })
      refresh()
    } catch (e) { setError(e.message) }
  }

  return (
    <div className="view">
      <div className="section-h">
        <div><div className="eyebrow">Registry</div><h1>Households</h1><div className="sub">Homes registered before the disaster, plus unverified quick-help requests.</div></div>
        <button type="button" className="btn pri" onClick={() => setEditing({ household: null, isNew: true })}>Register household</button>
      </div>
      <Notice>{error}</Notice>
      <div className="card tbl-wrap">
        <table className="tbl">
          <thead><tr><th>Box</th><th>Address</th><th>Dependency</th><th>Mobility</th><th>Backup</th><th>Record</th><th>Updated</th><th /></tr></thead>
          <tbody>
            {!rows.length && <tr><td colSpan="8" className="empty">No households found.</td></tr>}
            {rows.map((h) => (
              <tr key={h.box_id}>
                <td className="mono">{h.box_id}</td>
                <td className="wrap">{h.consent ? ([h.address, h.floor].filter(Boolean).join(', ') || '—') : <span className="muted">Hidden (no consent)</span>}</td>
                <td>{h.consent ? h.dependency : '—'}</td>
                <td>{h.consent ? (h.can_walk ? 'Can walk' : 'Cannot walk') : '—'}</td>
                <td className="mono">{h.consent && h.backup_hours != null ? `${h.backup_hours} h` : '—'}</td>
                <td>{h.verified === false ? <span className="pill soon"><span className="pip" />Unverified</span> : h.consent ? <span className="pill monitor"><span className="pip" />Verified</span> : <span className="pill closed"><span className="pip" />No consent</span>}</td>
                <td>{ago(h.updated_at)}</td>
                <td className="row end">
                  {h.consent && <button type="button" className="btn small" onClick={() => setEditing({ household: h, isNew: false })}>Edit</button>}
                  {h.consent && h.verified && <button type="button" className="btn small" onClick={() => resetPassword(h)}>Reset password</button>}
                  {h.verified === false && <button type="button" className="btn small" onClick={() => setEditing({ household: { ...h, verified: false }, isNew: false })}>Verify &amp; register</button>}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>

      {editing && (
        <Modal wide title={editing.isNew ? 'Register household' : `Edit ${editing.household.box_id}`} onClose={close}>
          <HouseholdForm household={editing.household} isNew={editing.isNew} submitLabel={editing.isNew || !editing.household.verified ? 'Register' : 'Save changes'} onSubmit={save} />
        </Modal>
      )}
      {issued && (
        <Modal title="Family login" onClose={closeIssued}>
          <p>Give these to the family. The password is shown <b>only once</b>, and they must change it at first sign-in.</p>
          <dl className="kv creds">
            <dt>Box ID</dt><dd className="mono">{issued.box_id}</dd>
            <dt>Temporary password</dt><dd className="mono">{issued.password}</dd>
          </dl>
          <div className="form-actions"><button type="button" className="btn pri" onClick={closeIssued}>I have noted it down</button></div>
        </Modal>
      )}
    </div>
  )
}
