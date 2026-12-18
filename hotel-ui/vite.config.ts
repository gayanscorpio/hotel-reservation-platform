import { defineConfig } from "vite";
import react from "@vitejs/plugin-react";

// The browser only talks to http://localhost:5173. Every /api call is forwarded to the API gateway (port 8080),
// so the page, the API and the refresh cookie share ONE origin: no CORS, and SameSite=Strict cookies just work.
export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    proxy: {
      "/api": { target: process.env.GATEWAY_URL ?? "http://localhost:8080", changeOrigin: false },
    },
  },
});
