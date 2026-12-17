# Built from TrackSeed/, because the backend also needs shared/: see docker-compose.prod.yml
FROM node:26-alpine
WORKDIR /app/backend
COPY backend/package.json backend/package-lock.json ./
RUN npm ci --omit=dev
COPY shared /app/shared
COPY backend/src ./src
ENV NODE_ENV=production HOST=0.0.0.0 PORT=3000
USER node
EXPOSE 3000
CMD ["node", "src/server.ts"]
