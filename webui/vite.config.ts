import path from "node:path"
import tailwindcss from "@tailwindcss/vite"
import react from "@vitejs/plugin-react"
import { defineConfig } from "vite"

// 构建输出直接写进模组资源目录（src/main/resources/webui），由 Java 端的 WebUiServer 从 classpath 提供。
// 开发时 `npm run dev` 起 5173 端口，/api 代理到正在运行的游戏（默认 127.0.0.1:17321）。
export default defineConfig({
  plugins: [react(), tailwindcss()],
  resolve: {
    alias: { "@": path.resolve(import.meta.dirname, "./src") },
  },
  build: {
    outDir: "../src/main/resources/webui",
    emptyOutDir: true,
  },
  server: {
    proxy: {
      "/api": { target: "http://127.0.0.1:17321", changeOrigin: true },
    },
  },
})
