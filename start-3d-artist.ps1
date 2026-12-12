$ErrorActionPreference = 'Stop'
Set-Location -LiteralPath $PSScriptRoot
if ((git branch --show-current) -ne 'codex/launch-3d') { throw 'Wrong worktree. Expected codex/launch-3d.' }
$cli = (Get-Command codex.exe -ErrorAction Stop).Source
Get-ChildItem Env: | Where-Object { $_.Name -match '^(CODEX_|OPENAI_)' } | ForEach-Object { Remove-Item -LiteralPath "Env:$($_.Name)" }
$env:CODEX_HOME = Join-Path $env:USERPROFILE '.codex-account2'
if (!(Test-Path -LiteralPath "$env:CODEX_HOME\config.toml")) { throw 'Missing account 2 configuration.' }
$env:GIT_AUTHOR_NAME = $env:GIT_COMMITTER_NAME = 'orcaonmars'
$env:GIT_AUTHOR_EMAIL = $env:GIT_COMMITTER_EMAIL = 'orcaonmars@users.noreply.github.com'
$Host.UI.RawUI.WindowTitle = 'Orbit | 3D artist | Account 2'
$brief = Get-Content -LiteralPath "$PSScriptRoot\docs\launch\3d\PROMPT.md" -Raw -Encoding UTF8
if (!(Test-Path -LiteralPath "$env:CODEX_HOME\auth.json" -PathType Leaf)) {
    Write-Host 'Choose account 2 in the browser. Enter credentials only on the official login page.' -ForegroundColor Cyan
    & $cli login
    if ($LASTEXITCODE -ne 0) { throw 'Sign-in incomplete. Run this launcher again to retry.' }
}
& $cli login status
if ($LASTEXITCODE -ne 0) { throw 'Account 2 has no valid session. Check its login in this window.' }
& $cli -C $PSScriptRoot $brief
