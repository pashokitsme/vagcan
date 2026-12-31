# Exporting a per-car profile (ODIS alone)

`vagcan export-profile` runs offline from the recorded car's `units.json` and the active ODIS
project. Before any car is recorded it fails with a hint; once `units --identify` has recorded
the sole car, `export-profile` picks it automatically and writes `~/.vagcan/cars/<VIN>/profile.vagprofile`,
or an explicit `-o` path.

```console
$ vagcan export-profile
? failed
error: no recorded cars under ~/.vagcan/cars

help: connect to the car and run `vagcan units --identify` or `vagcan watch` once

$ vagcan units --identify
? success
...

$ vagcan export-profile
? success
SIMVIN00000000001 · ODIS SIM00 · schema v1
4 units · 34 channels · 1 fault text · 1 dash page
sha256    [..]

WRITTEN
  ~/.vagcan/cars/SIMVIN00000000001/profile.vagprofile ([..] bytes)

$ vagcan export-profile SIMVIN00000000001 -o exported.vagprofile
? success
SIMVIN00000000001 · ODIS SIM00 · schema v1
4 units · 34 channels · 1 fault text · 1 dash page
sha256    [..]

WRITTEN
  exported.vagprofile ([..] bytes)

$ vagcan export-profile UNKNOWNVIN0000001
? failed
error: no record of UNKNOWNVIN0000001's control units at [HOME]/cars/UNKNOWNVIN0000001/units.json
...
```
