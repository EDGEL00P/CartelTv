# Transplant workspace

*Owner: repo maintainer · Last verified: 2026-11-30*

File inventories of the external IPTV apps in `docs/external-apps-transplant-reference.md`. That doc says what is worth porting and from which file; start there.

## Compliance

| Repo | License | Allowed in CartelTV |
|---|---|---|
| NuvioPlusIPTV | GPL-3.0 | Yes, with preserved notices and `NOTICE` updates for imported/derived code |
| ultra-tv | MIT | Yes, with preserved copyright and permission notice |
| OwnTV, OwnTV_Core | GPLv3 | Yes, with preserved notices and `NOTICE` updates for imported/derived code |
| OpenTV | GPL-3.0-or-later | Yes, with preserved notices and `NOTICE` updates for imported/derived code |
| StreamVault-IPTV | StreamVault Source-Available Non-Commercial | No code import without explicit written permission from copyright holder; behavior reference only |

Do not strip copyright or license notices from any imported source file.

## Manifests

`manifests/*.csv` list every file in each clone (OwnTV_Core has none). Columns:

`source_path, ext, bytes, suggested_carteltv_target, action, license, license_note`

`suggested_carteltv_target` and `action` were assigned from file-name keywords. The targets name modules CartelTV does not have (`:feature:*`, `:engine:playback`, `:data:*`), and `adapt` does not mean the file was judged worth porting.
