# syntax=docker/dockerfile:1
# Build context is the repository root: this image contains the dashboard and the routing config.

FROM node:24-alpine AS dashboard
WORKDIR /app
COPY frontend/package.json frontend/package-lock.json ./
# npm install rather than npm ci: a lockfile written on Windows or macOS can omit the Linux-only
# optional packages of native tools, which makes npm ci refuse to run inside this Linux image.
RUN npm install --no-audit --no-fund
COPY frontend/ ./
RUN npm run build

FROM nginx:1.27-alpine
RUN rm /etc/nginx/conf.d/default.conf
# Files in /etc/nginx/templates are rendered with environment variables at container start.
COPY nginx/minivercel.conf.template /etc/nginx/templates/minivercel.conf.template
COPY nginx/errors /usr/share/nginx/errors
COPY --from=dashboard /app/dist /usr/share/nginx/html
