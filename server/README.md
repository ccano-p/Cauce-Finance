# Optional household service

The 0.5.2 clients use the 0.5.1 Worker protocol. The repository has an empty service URL and a template with public sign-up disabled. The personal app works without deploying anything.

## Connect a test deployment

1. Work in a separate local copy. Copy `wrangler.example.toml` to `wrangler.toml` inside this directory. Choose a unique Worker name for a new test service. Keep the HOMES binding, Home class and migration.
2. Review [Cloudflare's deployment guide](https://developers.cloudflare.com/workers/get-started/guide/) and your account limits. To allow anyone with the endpoint to create a space, set `OPEN_SIGNUP` to `"yes"`. From this directory use `npx wrangler login` and `npx wrangler deploy` in your own Cloudflare account. Check the target account before deployment.
3. In both `web/index.html` and `android/app/src/main/assets/cauce.html`, set the empty `const service=''` to the same full HTTPS origin. Use the form `https://WORKER.SUBDOMAIN.workers.dev` with the actual lowercase host, without a path or trailing slash. The endpoint is a public address. Never put a secret in the client.
4. Give the cache in `web/sw.js` a new version, serve only the web folder over HTTPS, and rebuild Android. Keep deployment settings and local credentials out of commits.
5. On one device create a shared space. Send its invitation privately to a second test user. Verify the request code, approve it and test viewer access before granting editor rights. Use fictional data. To pause new registrations, set `OPEN_SIGNUP` to `"no"` and redeploy to the same Worker.

## Data handling

Treat invitation links as sensitive. The fragment contains the space key. Protect encrypted backups, which include participant credentials. Removing a member blocks future service access, but cannot erase information already copied to another device. For personal records, keep a separate backup.

The Worker stores encrypted content and access metadata. A daily rate limiter uses a digest derived from the connecting IP address and day. Review the code and hosting costs before offering public access. The optional legacy CREATE_KEY secret is unnecessary for the current client.

## Guía rápida en español

La aplicación personal funciona sin servidor. Para compartir, crea una copia local de la plantilla con el nombre `wrangler.toml`, elige un Worker nuevo y revisa los límites de tu cuenta. Activa `OPEN_SIGNUP` solo si aceptas altas públicas. Despliega el Worker y configura la misma dirección HTTPS en las dos constantes `service` indicadas arriba. Cambia la versión de caché, publica la web y recompila Android. El administrador debe aprobar a cada participante. Mantén en privado las invitaciones, los datos de despliegue y las copias cifradas.
