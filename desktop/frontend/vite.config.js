import { defineConfig, searchForWorkspaceRoot } from "vite";

// Fonts and the logo come straight from the site (../../site/assets): one source for the brand.
export default defineConfig({
  server: { fs: { allow: [searchForWorkspaceRoot(process.cwd()), "../../site/assets"] } },
});
