/// <reference types="vitest/config" />
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

// During development Vite serves the app (including /o/<code>/... routes) and forwards everything the Micronaut
// service owns to it: the JSON API and the server-side login redirects.
const backend = process.env.CREDVANE_BACKEND ?? 'http://localhost:9091';

export default defineConfig({
  plugins: [react()],
  server: {
    port: 5173,
    allowedHosts: [
        'glassbox.home'
    ],
    proxy: {
      '/api': backend,
      '/oauth': backend,
      '/login': backend,
    },
  },
  build: {
    outDir: 'dist',
    sourcemap: false,
  },
  test: {
    environment: 'jsdom',
    globals: true,
    setupFiles: ['./src/test/setup.ts'],
    css: false,
  },
});
