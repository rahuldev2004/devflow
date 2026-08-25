# ---------------------------------------------------------------------------
# Multi-stage build for the DevFlow web client.
#
# Stage one turns TypeScript into a directory of static files. Stage two is
# nginx serving that directory - no Node, no npm, nothing that can execute in
# production. The runtime image is a web server and a folder.
# ---------------------------------------------------------------------------

# --- Build stage -----------------------------------------------------------
FROM node:22-alpine AS build
WORKDIR /app

# package.json alone first, so the install layer is reused whenever only source
# files changed. `npm install` rather than `npm ci` because this repository has
# no package-lock.json yet; run `npm install` once locally, commit the lockfile
# it writes, and change this line to `npm ci` - that is the version that gives
# byte-identical builds.
COPY package.json ./
RUN npm install --no-audit --no-fund

COPY . .

# Vite reads VITE_* from the environment at build time and inlines the values
# into the bundle, so this has to be an ENV and not just an ARG. The default is
# the same relative path the dev server uses: requests go to this container's
# own origin and nginx forwards them, which keeps the browser on one origin and
# CORS out of the picture. Override it only when the API is on another host -
# and then add that origin to devflow.cors.allowed-origins on the backend, and to
# connect-src in docker/headers.conf, or the CSP will block what CORS allowed.
#
# One build argument, on purpose. Anything else the app needs to know about the
# deployment - whether the integrations are mocked, above all - it asks
# GET /api/auth/providers for at runtime, because a value inlined here goes stale
# the moment the backend is reconfigured and there is no way to tell from inside
# the bundle that it has.
ARG VITE_API_BASE_URL=/api
ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}

# `npm run build` is `tsc --noEmit && vite build`, so a type error fails the
# image build rather than shipping a bundle nobody typechecked.
RUN npm run build

# --- Run stage -------------------------------------------------------------
FROM nginx:1.27-alpine AS runtime

# The main config, the shared response headers, and a template for the server
# block. Files under /etc/nginx/templates are run through envsubst by the base
# image's entrypoint before nginx starts, which is how the two variables below
# become configurable at `docker run` time instead of frozen into the image.
COPY docker/nginx.conf /etc/nginx/nginx.conf
COPY docker/headers.conf /etc/nginx/headers.conf
COPY docker/default.conf.template /etc/nginx/templates/default.conf.template

COPY --from=build /app/dist /usr/share/nginx/html

# Where /api/* is forwarded. `backend` is the service name in docker-compose.yml.
# Substituted into the server block at container start; the proxy_pass there
# goes through a variable, so an unresolvable name is a 502 on that route rather
# than a container that will not start at all.
ENV BACKEND_ORIGIN=http://backend:8080

# Docker's embedded DNS server, which is what resolves `backend` above. It only
# exists for containers on a user-defined network - which is every container
# Compose starts. Override it with the host's resolver if you run this image on
# the default bridge.
ENV DNS_RESOLVER=127.0.0.11

# Non-root, like the API image. That means nginx cannot bind :80 or write to
# /var/run, so the listener moves to 8080 and every path nginx writes to is
# handed to the `nginx` user the base image already ships. /etc/nginx/conf.d has
# to be writable too: it is where the entrypoint puts the rendered template.
RUN chown -R nginx:nginx /usr/share/nginx/html /var/cache/nginx /etc/nginx/conf.d \
    && touch /tmp/nginx.pid \
    && chown nginx:nginx /tmp/nginx.pid
USER nginx

EXPOSE 8080

# Hits the SPA's own index, not /api - this checks that the web server is
# serving, and says nothing about whether the backend is up. Those are two
# separate failures and conflating them makes the frontend look broken when the
# database is the thing that is down.
HEALTHCHECK --interval=15s --timeout=5s --start-period=5s --retries=3 \
    CMD wget -qO- http://localhost:8080/ >/dev/null || exit 1

CMD ["nginx", "-g", "daemon off;"]
