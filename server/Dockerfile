# Build with this folder (server/) as the build context:
#   docker build -t ouchlive-server server
FROM node:22.20-alpine
WORKDIR /app
ENV NODE_ENV=production
COPY package.json package-lock.json ./
RUN npm ci --omit=dev
COPY src ./src
COPY docker-entrypoint.sh /usr/local/bin/docker-entrypoint
RUN mkdir -p /app/data && chown node:node /app/data
VOLUME ["/app/data"]
EXPOSE 8080
ENTRYPOINT ["docker-entrypoint"]
CMD ["node", "--disable-warning=ExperimentalWarning", "src/index.ts"]
