# 打包脚本：把 web/ 同步进工程，再发布成单文件 exe（输出到 dist/）
$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path

robocopy "$root\web" "$root\src\BAViewer\web" /MIR /NFL /NDL /NJH /NJS /NP | Out-Null
if ($LASTEXITCODE -ge 8) { throw "robocopy failed ($LASTEXITCODE)" }

dotnet publish "$root\src\BAViewer" -c Release -o "$root\dist"
Write-Host ""
Write-Host "done -> $root\dist"
