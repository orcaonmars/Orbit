Pagoda for Android {{VERSION}}.

{{CHANGES}}

## Install

Install `Pagoda-Android-{{VERSION}}.apk`. It needs Android 8.0 or newer, and updates a Pagoda you installed from this repository. [Install guide](https://github.com/orcaonmars/Orbit/blob/main/docs/INSTALL.md)

## Verify this download

1. Compare the file's SHA-256 with the list at the end. In PowerShell: `Get-FileHash <file>`. On Linux: `sha256sum <file>`.
2. Check that this repository built it, with the [GitHub CLI](https://cli.github.com): `gh attestation verify <file> -R orcaonmars/Orbit`
3. Check who signed it, with `apksigner` from the Android SDK: `apksigner verify --print-certs <file>`. It should show `CN=Orcaonmars` and this certificate SHA-256: `109d4c786e18c81137accd7469dce7a24e6c1f66cd441661389808f06a479cf0`

---

# 简体中文

{{CHANGES_ZH}}

## 安装

安装 `Pagoda-Android-{{VERSION}}.apk`。需要 Android 8.0 或更高版本，可直接更新从本仓库安装的 Pagoda。

## 校验下载的文件

1. 将文件的 SHA-256 与文末列表对比。PowerShell：`Get-FileHash <file>`；Linux：`sha256sum <file>`。
2. 用 [GitHub CLI](https://cli.github.com) 确认文件由本仓库构建：`gh attestation verify <file> -R orcaonmars/Orbit`
3. 用 Android SDK 中的 `apksigner` 查看签名者：`apksigner verify --print-certs <file>`。应显示 `CN=Orcaonmars`，证书 SHA-256 与上文第 3 步相同。

---

```
{{SHA256SUMS}}
```
