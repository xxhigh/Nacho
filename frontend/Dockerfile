FROM node:22-alpine AS build
WORKDIR /app/frontend
COPY frontend/package*.json ./
RUN if [ -f package-lock.json ]; then npm ci; else npm install; fi
COPY frontend/ ./
COPY tokens.css /app/tokens.css
RUN npm run build

FROM nginx:stable-alpine
ENV PORT=80
ENV BACKEND_ORIGIN=http://backend:8081
COPY frontend/nginx.conf /etc/nginx/templates/default.conf.template
COPY --from=build /app/frontend/dist /usr/share/nginx/html
EXPOSE 80
