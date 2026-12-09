# Stage 1: Build the Vite React application
FROM node:20-alpine AS build

WORKDIR /app

# Copy package files and install dependencies cleanly (no legacy-peer-deps)
COPY package*.json ./
RUN npm ci

# Optional build-time API URL override (leave blank for Nginx relative proxy)
ARG VITE_API_URL=""
ENV VITE_API_URL=$VITE_API_URL

# Copy source files and build
COPY . .
RUN npm run build

# Stage 2: Serve the application using Nginx
FROM nginx:stable-alpine

# Copy Vite dist files from Stage 1
COPY --from=build /app/dist /usr/share/nginx/html

# Replace default Nginx configuration
RUN rm /etc/nginx/conf.d/default.conf
COPY nginx.conf /etc/nginx/conf.d/default.conf

EXPOSE 80

CMD ["nginx", "-g", "daemon off;"]
