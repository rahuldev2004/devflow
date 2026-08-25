import tailwindcss from '@tailwindcss/vite';
import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

/**
 * Two things worth knowing about this file.
 *
 * The `/api` proxy means the browser talks to a single origin in development, so
 * CORS never enters the picture and the JWT travels the same path it will in
 * production behind one hostname. `devflow.cors.allowed-origins` on the backend
 * still matters for anyone running the two halves apart.
 *
 * There is no `resolve.alias`. An `@/` alias needs a filesystem path, which needs
 * `path`/`fileURLToPath`, which needs `@types/node` - a whole dependency and a
 * second tsconfig to spare a few `../`. Imports here are relative.
 */
export default defineConfig({
  plugins: [react(), tailwindcss()],

  server: {
    port: 5173,
    // Fail rather than silently move to 5174: the backend's OAuth redirect URI
    // and CORS list both name this port, and a shifted port breaks sign-in in a
    // way that looks like a server bug.
    strictPort: true,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
      '/v3/api-docs': { target: 'http://localhost:8080', changeOrigin: true },
      '/swagger-ui': { target: 'http://localhost:8080', changeOrigin: true },
    },
  },

  preview: {
    port: 4173,
    proxy: {
      '/api': { target: 'http://localhost:8080', changeOrigin: true },
    },
  },

  build: {
    outDir: 'dist',
    // Kept for production: the stack traces that matter are the ones from a
    // machine that is not this one.
    sourcemap: true,
    chunkSizeWarningLimit: 900,
  },
});
