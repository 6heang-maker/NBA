import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react';

export default defineConfig({
  plugins: [react()],
  server: {
    host: '127.0.0.1',
    proxy: { '/api': 'http://127.0.0.1:8080' },
  },
  build: {
    outDir: process.env.NBA_FRONTEND_OUT_DIR ?? 'dist',
    emptyOutDir: true,
  },
});
