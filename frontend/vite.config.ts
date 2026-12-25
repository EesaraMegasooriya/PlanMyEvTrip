import react from '@vitejs/plugin-react';
import { defineConfig } from 'vite';

// "npm run dev" shows changes at once; it needs ./start.sh running too, for the data.
export default defineConfig({
  plugins: [react()],
  server: { proxy: { '/api': 'http://127.0.0.1:8080' } },
  build: { chunkSizeWarningLimit: 1500 },
});
