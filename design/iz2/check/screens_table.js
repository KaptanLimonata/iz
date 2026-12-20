// Writes the "Ekranlar" table of design/iz2/README.md from constellation/inventory.js and puts it
// between the two marker lines of the README. Run: node design/iz2/check/screens_table.js
const fs = require("fs");
const path = require("path");
global.window = {};
require(path.join(__dirname, "..", "constellation", "inventory.js"));
const rows = window.IZ_SCREENS.map((s) => `| ${s.group} | ${s.title} | \`${s.id}\` | ${s.covers} |`).join("\n");
const readme = path.join(__dirname, "..", "README.md");
const text = fs.readFileSync(readme, "utf8");
const a = "<!-- ekranlar: başı -->", b = "<!-- ekranlar: sonu -->";
const i = text.indexOf(a), j = text.indexOf(b);
if (i < 0 || j < 0) throw new Error("markers missing in README.md");
const table = "| Grup | Ekran | Kimlik | İş 3 |\n|---|---|---|---|\n" + rows + "\n";
fs.writeFileSync(readme, text.slice(0, i + a.length) + "\n" + table + text.slice(j));
console.log(window.IZ_SCREENS.length + " screens");
