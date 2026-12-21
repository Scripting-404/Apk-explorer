# APK Explorer
- `release/ApkExplorer.apk`: Android 5.0+. Browse installed apps or APK files, decode binary XML, view text/images/hex, export files.
- `app/` + `build.sh`: source and build script (Debian/Ubuntu).
- `mcp/`: Cloudflare Worker MCP server (`apk_overview`, `apk_list`, `apk_read`). Deploy with `bash mcp/deploy.sh`.

## v2
File manager (create, edit, copy, move, rename, delete, zip, unzip, edit zip entries), Shizuku, and phone control over MCP (`phone_*` tools).
Editing an APK breaks its signature; re-sign it before installing.
