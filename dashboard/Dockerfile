# Built from TrackSeed/, because the dashboard also needs shared/: see docker-compose.prod.yml
FROM node:26-alpine AS build
WORKDIR /app/dashboard
COPY dashboard/package.json dashboard/package-lock.json ./
RUN npm ci
COPY shared /app/shared
COPY dashboard ./
RUN npm run build

FROM caddy:2-alpine
COPY dashboard/Caddyfile /etc/caddy/Caddyfile
COPY --from=build /app/dashboard/dist /srv
