#!/usr/bin/env python3
"""Create an ephemeral 100% synthetic ODIS SQLite fixture + config.toml for VHS demos.

Zero real VINs, zero real-car DIDs/scalings, zero vendor files.
Matches vag-data-db schema v6 (crates/data/vag-data-db/src/lib.rs).
"""

import os
import sqlite3
import sys
from pathlib import Path

PROJECT = "SIM00"
SOURCE_DIR = "/nowhere/SIM00-odis"
VIN = "SIMVIN00000000001"

SCHEMA = """
CREATE TABLE IF NOT EXISTS label_file (
    id           INTEGER PRIMARY KEY,
    name         TEXT NOT NULL UNIQUE,
    unit_address INTEGER,
    unit_name    TEXT,
    source_id    INTEGER REFERENCES source(id)
);
CREATE TABLE IF NOT EXISTS measurement (
    file_id     INTEGER NOT NULL REFERENCES label_file(id),
    block       INTEGER NOT NULL,
    field       INTEGER NOT NULL,
    name        TEXT NOT NULL,
    location    TEXT NOT NULL,
    description TEXT NOT NULL,
    unit        TEXT,
    range_min   REAL,
    range_max   REAL,
    source_id   INTEGER REFERENCES source(id)
);
CREATE TABLE IF NOT EXISTS redirect (
    file_id   INTEGER NOT NULL REFERENCES label_file(id),
    selector  TEXT,
    target    TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS adaptation (
    file_id     INTEGER NOT NULL REFERENCES label_file(id),
    channel     TEXT NOT NULL,
    idx         TEXT NOT NULL,
    name        TEXT NOT NULL,
    location    TEXT NOT NULL,
    description TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS long_coding (
    file_id  INTEGER NOT NULL REFERENCES label_file(id),
    byte     TEXT NOT NULL,
    bits     TEXT NOT NULL,
    value    TEXT NOT NULL,
    meaning  TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_measurement_lookup ON measurement(file_id, block, field);
CREATE INDEX IF NOT EXISTS idx_redirect_selector  ON redirect(selector);
CREATE INDEX IF NOT EXISTS idx_label_file_name    ON label_file(name);
CREATE INDEX IF NOT EXISTS idx_redirect_file      ON redirect(file_id);
CREATE INDEX IF NOT EXISTS idx_adaptation_file    ON adaptation(file_id);
CREATE INDEX IF NOT EXISTS idx_long_coding_file   ON long_coding(file_id);
CREATE TABLE IF NOT EXISTS source (
    id             INTEGER PRIMARY KEY,
    kind           TEXT NOT NULL,
    dir            TEXT NOT NULL,
    language       TEXT,
    root           TEXT,
    version        TEXT,
    detail         TEXT,
    parsed_at      TEXT,
    adaptations_at TEXT,
    units_at       TEXT,
    UNIQUE (kind, dir)
);
CREATE TABLE IF NOT EXISTS fault (
    source_id  INTEGER NOT NULL REFERENCES source(id),
    variant    TEXT NOT NULL,
    dop        TEXT NOT NULL,
    code       INTEGER NOT NULL,
    display    TEXT,
    text       TEXT,
    text_id    TEXT,
    short_name TEXT,
    level      INTEGER NOT NULL,
    temporary  INTEGER NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_fault_lookup ON fault(variant, code);
CREATE TABLE IF NOT EXISTS reading (
    id           INTEGER PRIMARY KEY,
    source_id    INTEGER NOT NULL REFERENCES source(id),
    variant      TEXT NOT NULL,
    did          INTEGER NOT NULL,
    name         TEXT NOT NULL,
    unit         TEXT,
    bit_offset   INTEGER NOT NULL,
    bit_length   INTEGER NOT NULL,
    signed       INTEGER NOT NULL,
    big_endian   INTEGER NOT NULL DEFAULT 1,
    text_id      TEXT,
    scaling      TEXT NOT NULL,
    factor       REAL,
    offset       REAL,
    anchor_raw   INTEGER,
    anchor_value REAL
);
CREATE TABLE IF NOT EXISTS reading_level (
    reading_id INTEGER NOT NULL REFERENCES reading(id),
    raw        INTEGER NOT NULL,
    meaning    TEXT NOT NULL,
    upper      INTEGER
);
CREATE INDEX IF NOT EXISTS idx_reading_lookup ON reading(variant, did);
CREATE INDEX IF NOT EXISTS idx_reading_level  ON reading_level(reading_id);
CREATE TABLE IF NOT EXISTS adaptation_channel (
    id           INTEGER PRIMARY KEY,
    source_id    INTEGER NOT NULL REFERENCES source(id),
    variant      TEXT NOT NULL,
    did          INTEGER NOT NULL,
    name         TEXT NOT NULL,
    unit         TEXT,
    bit_offset   INTEGER NOT NULL,
    bit_length   INTEGER NOT NULL,
    signed       INTEGER NOT NULL,
    big_endian   INTEGER NOT NULL DEFAULT 1,
    text_id      TEXT,
    scaling      TEXT NOT NULL,
    factor       REAL,
    offset       REAL,
    anchor_raw   INTEGER,
    anchor_value REAL
);
CREATE TABLE IF NOT EXISTS adaptation_level (
    adaptation_id INTEGER NOT NULL REFERENCES adaptation_channel(id),
    raw           INTEGER NOT NULL,
    meaning       TEXT NOT NULL,
    upper         INTEGER
);
CREATE INDEX IF NOT EXISTS idx_adaptation_lookup ON adaptation_channel(variant, did);
CREATE INDEX IF NOT EXISTS idx_adaptation_level  ON adaptation_level(adaptation_id);
CREATE TABLE IF NOT EXISTS registry_row (
    id            INTEGER PRIMARY KEY,
    source_id     INTEGER NOT NULL REFERENCES source(id),
    variant       TEXT NOT NULL,
    section       TEXT NOT NULL,
    line          INTEGER NOT NULL,
    key           INTEGER NOT NULL,
    identifier    INTEGER,
    ordinal       INTEGER,
    lead          INTEGER,
    case_lower    INTEGER,
    case_upper    INTEGER,
    kind          INTEGER,
    signed        INTEGER NOT NULL,
    big_endian    INTEGER NOT NULL,
    bit_offset    INTEGER,
    bit_length    INTEGER,
    factor        REAL,
    offset        REAL,
    table_id      INTEGER,
    constant      TEXT,
    unit          TEXT,
    name          TEXT,
    text_id       TEXT,
    raw           TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS registry_level (
    registry_row_id INTEGER NOT NULL REFERENCES registry_row(id),
    raw             INTEGER NOT NULL,
    upper           INTEGER NOT NULL,
    meaning         TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_registry_row_lookup ON registry_row(variant, section, identifier);
CREATE INDEX IF NOT EXISTS idx_registry_level      ON registry_level(registry_row_id);
CREATE TABLE IF NOT EXISTS unit_name (
    source_id    INTEGER NOT NULL REFERENCES source(id) ON DELETE CASCADE,
    variant      TEXT NOT NULL,
    base_variant TEXT NOT NULL,
    link         TEXT NOT NULL,
    name         TEXT,
    address      INTEGER
);
CREATE INDEX IF NOT EXISTS idx_unit_name_variant ON unit_name(variant);
PRAGMA user_version = 6;
"""


def build_fixture(home: Path) -> None:
    project_dir = home / "data" / PROJECT
    project_dir.mkdir(parents=True, exist_ok=True)
    db_path = project_dir / "cache.sqlite"
    if db_path.exists():
        db_path.unlink()

    conn = sqlite3.connect(db_path)
    try:
        conn.executescript(SCHEMA)
        cur = conn.cursor()

        cur.execute(
            """
            INSERT INTO source
                (kind, dir, language, root, version, detail, parsed_at, adaptations_at, units_at)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            (
                "odis",
                SOURCE_DIR,
                "eng",
                SOURCE_DIR,
                "SIM00-demo",
                "synthetic demo fixture",
                "2026-12-04T00:00:00.000Z",
                "2026-12-04T00:00:00Z",
                "2026-12-04T00:00:00Z",
            ),
        )
        source_id = cur.lastrowid

        # Control unit names and hex VAG diagnostic addresses
        unit_names = [
            ("EV_SimEngine_001", "BV_SimEngine", "LL_SimEngine", "Sim Engine", 0x01),
            ("EV_SimGear_001", "BV_SimGear", "LL_SimGear", "Sim Gearbox", 0x02),
            ("EV_SimGateway_001", "BV_SimGateway", "LL_SimGateway", "Sim Gateway", 0x19),
            ("EV_SimBrake_001", "BV_SimBrake", "LL_SimBrake", "Sim Brakes", 0x03),
            ("EV_SimCluster_001", "BV_SimCluster", "LL_SimCluster", "Sim Dash Board", 0x17),
        ]
        cur.executemany(
            """
            INSERT INTO unit_name (source_id, variant, base_variant, link, name, address)
            VALUES (?, ?, ?, ?, ?, ?)
            """,
            [(source_id, *row) for row in unit_names],
        )

        # Synthetic readings for watch and measure
        # (variant, did, name, unit, bit_offset, bit_length, signed, big_endian, text_id, scaling, factor, offset)
        readings = [
            (
                "EV_SimGear_001",
                0x1010,
                "Vehicle speed",
                "km/h",
                0,
                16,
                0,
                1,
                "IDE00075",
                "linear",
                0.01,
                0.0,
            ),
            (
                "EV_SimGear_001",
                0x1011,
                "Engaged gear",
                None,
                0,
                8,
                0,
                1,
                "IDE02736",
                "enum",
                None,
                None,
            ),
            (
                "EV_SimEngine_001",
                0xF40C,
                "Engine speed",
                "1/min",
                0,
                16,
                0,
                1,
                "IDE00021",
                "linear",
                0.25,
                0.0,
            ),
            (
                "EV_SimEngine_001",
                0xF40D,
                "Vehicle speed",
                "km/h",
                0,
                8,
                0,
                1,
                "IDE00075",
                "linear",
                1.0,
                0.0,
            ),
            (
                "EV_SimEngine_001",
                0xF449,
                "Accelerator pedal position",
                "%",
                0,
                8,
                0,
                1,
                "IDE00086",
                "linear",
                100.0 / 255.0,
                0.0,
            ),
            (
                "EV_SimEngine_001",
                0x1002,
                "Boost pressure actual",
                "bar",
                0,
                16,
                0,
                1,
                "IDE00191",
                "linear",
                0.001,
                0.0,
            ),
            (
                "EV_SimEngine_001",
                0x1003,
                "Boost pressure specified",
                "bar",
                0,
                16,
                0,
                1,
                "IDE00190",
                "linear",
                0.001,
                0.0,
            ),
            (
                "EV_SimEngine_001",
                0x1001,
                "Oil temperature",
                "°C",
                0,
                8,
                0,
                1,
                "IDE00196",
                "linear",
                1.0,
                -40.0,
            ),
            (
                "EV_SimEngine_001",
                0xF405,
                "Coolant temperature",
                "°C",
                0,
                8,
                0,
                1,
                "IDE00025",
                "linear",
                1.0,
                -40.0,
            ),
        ]

        gear_reading_id = None
        for row in readings:
            cur.execute(
                """
                INSERT INTO reading
                    (source_id, variant, did, name, unit, bit_offset, bit_length,
                     signed, big_endian, text_id, scaling, factor, offset)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                (source_id, *row),
            )
            if row[0] == "EV_SimGear_001" and row[1] == 0x1011:
                gear_reading_id = cur.lastrowid

        # Enum levels for engaged gear (upper = raw on every level)
        gear_levels = [
            (0, "N", 0),
            (1, "1", 1),
            (2, "2", 2),
            (3, "3", 3),
            (4, "4", 4),
        ]
        cur.executemany(
            "INSERT INTO reading_level (reading_id, raw, meaning, upper) VALUES (?, ?, ?, ?)",
            [(gear_reading_id, raw, meaning, upper) for raw, meaning, upper in gear_levels],
        )

        # Synthetic fault texts
        faults = [
            (
                "EV_SimEngine_001",
                "DTCDOP_SIM",
                0x000129,
                "P000129",
                "Made-up boost pressure sensor: signal too high",
                None,
                None,
                2,
                0,
            ),
            (
                "EV_SimBrake_001",
                "DTCDOP_SIM",
                0x047120,
                "P047120",
                "Made-up wheel speed sensor: open circuit",
                None,
                None,
                2,
                0,
            ),
        ]
        cur.executemany(
            """
            INSERT INTO fault
                (source_id, variant, dop, code, display, text, text_id, short_name, level, temporary)
            VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """,
            [(source_id, *row) for row in faults],
        )

        # Synthetic ODIS freeze-frame multiplexer rows (section = 'FFMUX', lead = 100 + record_length)
        ffmux_fields = [
            # (key, lead, bit_offset, bit_length, factor, offset, unit, name)
            (1, 102, 0, 8, 1.0, 0.0, None, "Priority"),
            (1, 102, 8, 8, 1.0, 0.0, None, "Occurrence count"),
            (2, 110, 0, 8, 1.0, 0.0, None, "Aging counter"),
            (2, 110, 8, 24, 1.0, 0.0, "km", "Mileage"),
            (0x70, 104, 0, 16, 0.25, 0.0, "1/min", "Engine speed"),
            (0x70, 104, 16, 8, 0.1, 0.0, "V", "Battery voltage"),
        ]
        for variant in ("EV_SimEngine_001", "EV_SimBrake_001"):
            for line, (key, lead, bit_offset, bit_length, factor, offset, unit, name) in enumerate(
                ffmux_fields, start=1
            ):
                cur.execute(
                    """
                    INSERT INTO registry_row
                        (source_id, variant, section, line, key, lead, kind, signed, big_endian,
                         bit_offset, bit_length, factor, offset, unit, name, raw)
                    VALUES (?, ?, 'FFMUX', ?, ?, ?, 0, 0, 1, ?, ?, ?, ?, ?, ?, '')
                    """,
                    (
                        source_id,
                        variant,
                        line,
                        key,
                        lead,
                        bit_offset,
                        bit_length,
                        factor,
                        offset,
                        unit,
                        name,
                    ),
                )

        conn.commit()
    finally:
        conn.close()

    config_toml = f"""# Synthetic demo configuration (auto-generated by docs/demos/mkfixture.py)
project = "{PROJECT}"
hz = 10.0

[favourites]
{VIN} = ["7E0:F40C:0", "7E0:1002:0", "7E0:1003:0", "7E0:1001:0", "7E0:F405:0", "7E1:1010:0", "7E1:1011:0"]

[charted]
{VIN} = ["7E0:F40C:0", "7E0:1002:0"]
"""
    (home / "config.toml").write_text(config_toml, encoding="utf-8")


def main() -> int:
    if len(sys.argv) != 2:
        print(f"usage: {sys.argv[0]} <output-vagcan-home>", file=sys.stderr)
        return 2
    home = Path(sys.argv[1]).resolve()
    home.mkdir(parents=True, exist_ok=True)
    build_fixture(home)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
