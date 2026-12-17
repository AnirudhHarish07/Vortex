# LifeLine frontend

React + Vite dashboard for the Vortex LifeLine backend (`../backend`).

## Run it

1. Start the backend (port 4000):

   ```powershell
   cd ..\backend
   npm start
   ```

   On Node 24, run `npm install better-sqlite3@^12` once first; version 11 has no working build there.

2. Optional: load the demo households, alerts and resources.

   ```powershell
   node scripts/seed-demo.js
   ```

   Add `--reset` to remove the demo data and add it again, which restarts the countdowns.

3. Start the frontend and open http://localhost:3000:

   ```powershell
   npm install
   npm run dev
   ```

## Who sees what

| Sign in as | Pages |
| --- | --- |
| Super admin (`BOOTSTRAP_SUPERADMIN_*` in the backend `.env`) | Everything, plus Accounts and Audit Log |
| Admin / responder | Dashboard, Live Map, Alerts, Power Outages, Households, Resources |
| Family (box ID + temporary password issued at registration) | Their own requests and household details |
| Nobody (public) | Quick help form at `#/help` |

## Deploying

- **Vercel:** set the root directory to this folder and `VITE_API_URL` to the Render backend URL. Add the Vercel URL to the backend's `ALLOWED_ORIGINS`.
- **Offline laptop:** `npm run build`, then `npm run preview`. Fonts are bundled; only map tiles need internet, and the ranked list keeps working without them.
