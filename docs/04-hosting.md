# Hosting on the home server

PlanMyEvTrip runs in its own container on `eesara-server`, separate from the other projects there.

| Item | Value |
|---|---|
| Folder | `~/planmyevtrip` |
| Compose project | `planmyevtrip` |
| Address on the server | `http://localhost:8110` (not reachable from outside) |
| Limits | 512 MB memory, 1 processor core |
| Public address | `https://ev.eesara.com`, through the existing Cloudflare Tunnel |
| Driver reports, and earlier accounts | Docker volume `planmyevtrip_state` |

The site is open to everyone, without a login, since 26 December 2026. The steps in "Before going public" in [the plan](03-plan-and-risks.md) are still open.

To close it again, set `APP_LOGIN: "on"` in `compose.yaml` and run `docker compose up -d`. Earlier accounts work again. If the owner has no password yet, the one-time link is in `/app/state/owner-invite.txt` inside the container.

The address comes from the existing Cloudflare Tunnel: `ev.eesara.com`, type HTTP, URL `localhost:8110`.

## Update it

On the Mac, in the project folder:

```sh
./deploy/make-release.sh
scp -i ~/.ssh/eesara_server deploy/planmyevtrip-release.tar.gz eesara@100.98.166.34:
ssh -i ~/.ssh/eesara_server eesara@100.98.166.34 \
  'tar -xzf planmyevtrip-release.tar.gz && cd planmyevtrip && docker compose up -d --build'
```

## Remove a bad report

This shows the private link to the page where reports can be removed or put back. Do not share it.

```sh
ssh -i ~/.ssh/eesara_server eesara@100.98.166.34 'docker exec planmyevtrip-app-1 cat /app/state/moderator-link.txt'
```

If the link gets out, delete that file inside the container and restart the app; a new link is made.

## Look after it

Run these on the server, inside `~/planmyevtrip`. They affect only this project.

| Task | Command |
|---|---|
| See its log | `docker compose logs --tail 50` |
| Stop it | `docker compose stop` |
| Start it | `docker compose up -d` |
