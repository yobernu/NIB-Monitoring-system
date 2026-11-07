// Copies the production build (dist/) into the Spring Boot static folder so `mvn package`
// produces a single JAR serving the current UI. Every entry of dist/ replaces its counterpart.
import { cpSync, existsSync, readdirSync, rmSync } from 'node:fs';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const dist = resolve(root, 'dist');
const target = resolve(root, '../backend/src/main/resources/static');

if (!existsSync(resolve(dist, 'index.html'))) {
  console.error('dist/index.html not found — run `vite build` first.');
  process.exit(1);
}
if (!existsSync(target)) {
  console.error(`Backend static folder not found: ${target}`);
  process.exit(1);
}

for (const entry of readdirSync(dist)) {
  rmSync(resolve(target, entry), { recursive: true, force: true });
  cpSync(resolve(dist, entry), resolve(target, entry), { recursive: true });
}
console.log(`Embedded frontend build into ${target}`);
