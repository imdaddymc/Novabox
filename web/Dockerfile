FROM node:22-alpine
RUN apk add --no-cache ffmpeg
WORKDIR /app
COPY . .
ENV PORT=10000 NODE_ENV=production
EXPOSE 10000
CMD ["node", "server.js"]
