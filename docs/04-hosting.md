# Hosting on the home server

PlanMyEvTrip runs in its own container on `eesara-server`, separate from the other projects there.

| Item | Value |
|---|---|
| Folder | `~/planmyevtrip` |
| Compose project | `planmyevtrip` |
| Address on the server | `http://localhost:8110` (not reachable from outside) |
| Limits | 512 MB memory, 1 processor core |
| Public address | `https://ev.eesara.com`, through the existing Cloudflare Tunnel |
| Accounts and activity | Docker volume `planmyevtrip_state`, kept when the app is updated |

**Keep the login on.** The operators have not given permission to show their data publicly. Never set `APP_LOGIN=off` on the server. See "Before going public" in [the plan](03-plan-and-risks.md).

## First time

1. In the Cloudflare dashboard, open the existing tunnel and add a public hostname: `ev.eesara.com`, type HTTP, URL `localhost:8110`. Leave the other hostnames as they are.
2. Show the owner's one-time link, open it and choose a password. It works once and lasts 7 days; restarting the app writes a new one until it is used.

   ```sh
   ssh -i ~/.ssh/eesara_server eesara@100.98.166.34 \
     'docker exec planmyevtrip-app-1 cat /app/state/owner-invite.txt'
   ```

## People

Sign in as the owner and open **People** to invite someone, see activity, send a new password link, block or remove. A blocked person is signed out at once.

## Update it

On the Mac, in the project folder:

```sh
./deploy/make-release.sh
scp -i ~/.ssh/eesara_server deploy/planmyevtrip-release.tar.gz eesara@100.98.166.34:
ssh -i ~/.ssh/eesara_server eesara@100.98.166.34 \
  'tar -xzf planmyevtrip-release.tar.gz && cd planmyevtrip && docker compose up -d --build'
```

## Look after it

Run these on the server, inside `~/planmyevtrip`. They affect only this project.

| Task | Command |
|---|---|
| See its log | `docker compose logs --tail 50` |
| Stop it | `docker compose stop` |
| Start it | `docker compose up -d` |
