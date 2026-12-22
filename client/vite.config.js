import { defineConfig } from 'vite';
import react from '@vitejs/plugin-react-swc';

export default defineConfig({
    plugins: [react()],
    server: {
        proxy: {
            '/api': {
                target: 'http://localhost:8081',
                changeOrigin: true,
            },
            '/oauth2': {
                target: 'http://localhost:8081',
                changeOrigin: true,
            },
            '/login/oauth2': {
                target: 'http://localhost:8081',
                changeOrigin: true,
            }
        }
    }
});