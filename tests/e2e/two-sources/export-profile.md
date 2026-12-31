# Exporting a per-car profile with both sources installed

One source per run, never mixed: the car's `dash.toml` names `01:1003`, which only VCDS
describes. The default ODIS export includes ODIS fault text and skips the incompatible
`dash.toml` with a warning on stderr instead of borrowing from VCDS; `--source vcds` resolves
`dash.toml` cleanly and exports `0 fault texts` (no VCDS fault pool).

```console
$ vagcan units --identify
? success
...

$ vagcan export-profile
? success
warning: skipped ~/.vagcan/dash/SIMVIN00000000002/dash.toml: [..]
SIMVIN00000000002 · ODIS SIM00 · schema v1
4 units · 33 channels · 1 fault text · no dash.toml
sha256    [..]

WRITTEN
  ~/.vagcan/cars/SIMVIN00000000002/profile.vagprofile ([..] bytes)

$ vagcan --source vcds export-profile
? success
SIMVIN00000000002 · VCDS · schema v1
4 units · 34 channels · 0 fault texts · 1 dash page
sha256    [..]

WRITTEN
  ~/.vagcan/cars/SIMVIN00000000002/profile.vagprofile ([..] bytes)

```
