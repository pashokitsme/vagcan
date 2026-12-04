#!/usr/bin/env bash
# Reproducible terminal demo renderer: Charm VHS + vagcan dev sim + ffmpeg + img2webp.
#
# Usage:
#   docs/demos/run-demos.sh                  # render all 5 demos
#   docs/demos/run-demos.sh info watch       # render selected demos
#
# Environment overrides (swap in a real car without editing any .tape file):
#   VAGCAN_DEMO_DEVICE   Use an existing serial/BLE device instead of spawning vag-uds-sim
#   VAGCAN_DEMO_CAR      Alternate car.toml profile for vag-uds-sim (default: docs/demos/car.toml)
#   VAGCAN_DEMO_HOME     Use an existing VAGCAN_HOME instead of generating the synthetic fixture
#   VAGCAN_DEMO_SKIP_BUILD=1  Skip `cargo build --release -p vag-cli --bin vagcan`

set -euo pipefail

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)"
cd "$REPO_ROOT"

for tool in vhs ffmpeg img2webp python3; do
	if ! command -v "$tool" >/dev/null 2>&1; then
		echo "error: required tool '$tool' is not on PATH" >&2
		case "$tool" in
			vhs) echo "help: install Charm VHS with \`brew install vhs\`" >&2 ;;
			ffmpeg) echo "help: install ffmpeg with \`brew install ffmpeg\`" >&2 ;;
			img2webp) echo "help: install libwebp with \`brew install webp\`" >&2 ;;
		esac
		exit 1
	fi
done

TARGET_DIR="${CARGO_TARGET_DIR:-$REPO_ROOT/target}"
case "$TARGET_DIR" in
	/*) ;;
	*) TARGET_DIR="$REPO_ROOT/$TARGET_DIR" ;;
esac

if [ "${VAGCAN_DEMO_SKIP_BUILD:-0}" != "1" ]; then
	echo "Building clean release vagcan binary..."
	cargo build --release -p vag-cli --bin vagcan
fi

VAGCAN_BIN="$TARGET_DIR/release/vagcan"
if [ ! -x "$VAGCAN_BIN" ]; then
	echo "error: release binary not found at $VAGCAN_BIN" >&2
	exit 1
fi
export PATH="$TARGET_DIR/release:$PATH"

TMPDIR_DEMO="$(mktemp -d)"
SIM_PID=""

stop_sim() {
	if [ -n "${SIM_PID:-}" ]; then
		kill "$SIM_PID" 2>/dev/null || true
		wait "$SIM_PID" 2>/dev/null || true
		SIM_PID=""
	fi
}

cleanup() {
	stop_sim
	rm -rf "$TMPDIR_DEMO"
	rm -rf "$REPO_ROOT/target/demo-frames"
}
trap cleanup EXIT

CAR_PROFILE="${VAGCAN_DEMO_CAR:-$REPO_ROOT/docs/demos/car.toml}"
OUT_DIR="$REPO_ROOT/docs/assets/demos"
mkdir -p "$OUT_DIR"

start_sim() {
	stop_sim
	local port_file="$TMPDIR_DEMO/port"
	rm -f "$port_file"
	vagcan dev sim "$CAR_PROFILE" >"$port_file" 2>"$TMPDIR_DEMO/sim.log" &
	SIM_PID=$!

	local port=""
	local deadline=$((SECONDS + 10))
	while [ "$SECONDS" -lt "$deadline" ]; do
		if ! kill -0 "$SIM_PID" 2>/dev/null; then
			echo "error: vagcan dev sim exited prematurely" >&2
			cat "$TMPDIR_DEMO/sim.log" >&2 || true
			exit 1
		fi
		if [ -s "$port_file" ]; then
			port="$(head -n 1 "$port_file" | tr -d '\r\n')"
			if [ -n "$port" ] && [ -c "$port" ]; then
				export VAGCAN_DEVICE="$port"
				return 0
			fi
		fi
		sleep 0.1
	done

	echo "error: timed out waiting for vagcan dev sim PTY" >&2
	cat "$TMPDIR_DEMO/sim.log" >&2 || true
	exit 1
}

if [ "$#" -gt 0 ]; then
	TAPES=("$@")
else
	TAPES=(info units faults watch measure)
fi

for name in "${TAPES[@]}"; do
	tape="$REPO_ROOT/docs/demos/${name}.tape"
	if [ ! -f "$tape" ]; then
		echo "error: tape not found: $tape" >&2
		exit 1
	fi

	if [ -n "${VAGCAN_DEMO_HOME:-}" ]; then
		export VAGCAN_HOME="$VAGCAN_DEMO_HOME"
	else
		export VAGCAN_HOME="$TMPDIR_DEMO/home-$name"
		rm -rf "$VAGCAN_HOME"
		python3 "$REPO_ROOT/docs/demos/mkfixture.py" "$VAGCAN_HOME"
	fi

	frames_root="$REPO_ROOT/target/demo-frames"
	mp4_path="$frames_root/${name}.mp4"
	frames_dir="$frames_root/$name"
	rm -rf "$mp4_path" "$frames_dir"
	mkdir -p "$frames_dir"

	if [ -n "${VAGCAN_DEMO_DEVICE:-}" ]; then
		export VAGCAN_DEVICE="$VAGCAN_DEMO_DEVICE"
	else
		start_sim
	fi

	echo "Recording ${name}..."
	vhs "$tape"

	stop_sim

	if [ ! -s "$mp4_path" ]; then
		echo "error: VHS produced no output at $mp4_path" >&2
		exit 1
	fi

	ffmpeg -loglevel error -i "$mp4_path" "$frames_dir/frame-%05d.png"

	out_webp="$OUT_DIR/${name}.webp"
	python3 - "$frames_dir" "$out_webp" "$name" << 'PYEOF'
import glob, hashlib, os, shutil, subprocess, sys

frames_dir, out_webp, name = sys.argv[1], sys.argv[2], sys.argv[3]
frames = sorted(glob.glob(f"{frames_dir}/frame-*.png"))
if not frames:
    raise SystemExit(f"error: no extracted PNG frames in {frames_dir}")

still_dir = os.environ.get("VAGCAN_DEMO_STILL_DIR")
if still_dir:
    os.makedirs(still_dir, exist_ok=True)
    for tag, frac in (("mid", 0.65), ("end", 0.90)):
        idx = min(len(frames) - 1, int(len(frames) * frac))
        shutil.copy2(frames[idx], os.path.join(still_dir, f"{name}-{tag}.png"))

# Coalesce consecutive identical frames so pauses cost 1 frame instead of 60+
FRAME_MS = 50  # 20 fps
collapsed = []
prev_hash = None
for path in frames:
    h = hashlib.sha256(open(path, "rb").read()).digest()
    if h == prev_hash and collapsed:
        collapsed[-1][1] += FRAME_MS
    else:
        collapsed.append([path, FRAME_MS])
        prev_hash = h

cmd = ["img2webp", "-loop", "0", "-lossy", "-q", "75", "-m", "4"]
for path, dur_ms in collapsed:
    cmd.extend(["-d", str(dur_ms), path])
cmd.extend(["-o", out_webp])

print(f"Encoding {len(frames)} raw frames ({len(collapsed)} unique) -> {out_webp}...")
subprocess.run(cmd, check=True)
PYEOF

	rm -rf "$mp4_path" "$frames_dir"
	size_bytes="$(wc -c < "$out_webp" | tr -d ' ')"
	echo "  wrote docs/assets/demos/${name}.webp (${size_bytes} B)"
done
