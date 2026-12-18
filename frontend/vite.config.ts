import react from "@vitejs/plugin-react";
import { defineConfig } from "vite";

// The build goes into the Spring Boot app, which serves it. Nothing is loaded from the internet.
export default defineConfig({
  plugins: [react()],
  build: {
    outDir: "../src/main/resources/static",
    emptyOutDir: true,
    rolldownOptions: {
      output: { entryFileNames: "assets/app.js", assetFileNames: (asset) => asset.names[0]?.endsWith(".css") ? "assets/app.css" : "assets/[name][extname]" },
    },
  },
  server: { proxy: { "/api": "http://localhost:8080" } },
});
