# Exporting a per-car profile (VCDS alone)

With no ODIS project on the machine, `vagcan export-profile` compiles strictly from the VCDS
store. With no fault-text pool installed it writes `0 fault texts` and explains why under `-v`.

```console
$ vagcan units --identify
? success
...

$ vagcan -v export-profile
? success
note: 2 control units of this car have no channels yet: the project was set up from a VCDS installation before this tool wrote down where it is, and its own note of it (/nowhere/sim-vcds/Labels) is not a directory on this machine holding UDS_EV — re-run `vagcan setup <VCDS installation>`
VCDS installation has no fault text — exported without DTC descriptions
SIMVIN00000000002 · VCDS · schema v1
4 units · 32 channels · 0 fault texts · no dash.toml
sha256    [..]

WRITTEN
  ~/.vagcan/cars/SIMVIN00000000002/profile.vagprofile ([..] bytes)

```
