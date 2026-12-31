//! What `setup` was told to learn this car from, and how it was told.
//!
//! `setup` used to take one argument and mean one thing by it: a VCDS
//! installation, or nothing and an offer to download one. There are two sources
//! now — a VCDS installation and an extracted ODIS-Service project — and no
//! argument can be read as both, so the question has to be asked. This module
//! is the asking: the four ways in, the copy that tells them apart, the
//! directory each one then needs, and what to say when the directory is the
//! wrong one.
//!
//! **The ODIS project leads, and that is a reversal.** This module first
//! ordered the menu by how many people have one, which put the VCDS
//! installation on top: offering VW's own dealer data first, pre-highlighted
//! and one Enter away, made the default answer the one almost nobody could
//! give. That was right while ODIS was a second source bolted onto a
//! VCDS-shaped tool, and it stopped being right when the tool was rebuilt
//! around it.
//!
//! What decided it is not preference. A VCDS label file carries a
//! measurement's *name* and provably not the join from that name to the
//! identifier it is read from, nor its scaling — refuted structurally, twice
//! (`research/.archive/labels/rod-labels.md` §4.0c). An ODIS project carries the whole
//! chain and declares it per ECU variant, and three rows this project had
//! proved by driving came back identical out of the ODIS file with no drive,
//! two of them engine-speed channels with opposite byte order. So the top two
//! rows are both the ODIS project — paired with a VCDS installation, then alone.
//!
//! **The two sources compose, and the top row is that composition.** ODIS
//! leads wherever it describes a channel; a VCDS installation adds fault text
//! and, for the cars this machine has met, the channels ODIS lacks. It could one day give the
//! wording too — `TTTEXT.ROD` names the same `IDE`/`MAS` ids an ODIS row
//! carries, and `odx-ids.json` keeps which — but nothing reads that join yet,
//! so an ODIS channel keeps ODIS's phrasing. Offering the pair as a first-class
//! answer is better than leaving somebody to discover it by running `setup`
//! twice.
//!
//! **What the VCDS line may not claim.** An earlier version of it said VCDS
//! supplies fault names, implying ODIS cannot. ODIS can: the project carries
//! `DTC_*` objects in six figures with their descriptions in the clear. What is
//! missing is a loader, which is a limit of this build and not a property of
//! the format, and shipped copy must not freeze a temporary gap into a claim
//! about the sources. Nor does the line lean on "units ODIS misses" — that was
//! two of fifteen on one car under one project, which is a sample of one. What
//! is durably true is what VCDS is *for*: a car no ODIS project covers, or a
//! person who cannot get one. It also provably does not carry scalings
//! (`research/.archive/labels/rod-labels.md` §4.0c) and has no per-variant channel list
//! at all, which is why it is no longer the answer on top.
//!
//! **A folder is asked for two ways, and which one is itself a menu.** The
//! typed path was the only way in for as long as this module existed, and the
//! argument for it still holds — a path is usually already in the person's
//! hands, and dropping a folder on a terminal pastes one. What it is not is the
//! only way anybody wants to answer, and the alternative is not a hotkey buried
//! in the prompt: it is [`HOW_MENU`], drawn by the same [`Asker::ask`] the
//! source question uses. The dialog itself is behind [`Dialog`] for the reason
//! everything else here is behind a trait — a test that opened a real panel
//! would hang on the machine that runs it.
//!
//! **A wrong directory is the ordinary failure, not an exceptional one.** The
//! two misses seen in practice are pointing at `Labels/` inside an installation
//! and pointing at `~/Downloads` instead of `~/Downloads/SK37X`, and both are a
//! person who is looking straight at the right folder. So a refusal says what
//! was expected *and*, where it can tell, which folder they meant — and then
//! asks again rather than ending the command.
//!
//! **Nothing here reads a file.** A directory is recognised by which names are
//! in it, which is all that can be known before `vag_data_labels::odis` or the label
//! parsers get their hands on it. Being wrong in the permissive direction is
//! cheap — the parser says so, in more detail than this could — and being wrong
//! in the strict direction turns somebody's real project away at the door.

use std::path::{Path, PathBuf};

use anyhow::Result;

use crate::ui::menu::{Asker, Item};
use vag_cli_core::project::allowed;

/// The name an unnamed project gets.
///
/// D3 of the plan: the S42 chassis-type lookup that would derive a real
/// identifier for a VCDS-only car is not built, and nothing here pretends
/// otherwise. It is a placeholder, and it is only ever *offered* — see
/// [`project_id`], which prefers a project that already exists.
pub(crate) const DEFAULT_ID: &str = "default";

/// The most a project name may be. A directory name, not a sentence.
const MAX_ID: usize = 64;

/// What an extracted ODIS project has in it that nothing else does.
///
/// The string pool, under either spelling: a project shipped compressed and one
/// somebody has already gunzipped are the same project, and `vag_data_labels::odis` is
/// the authority on which it can actually read.
const ODIS_STRINGS: [&str; 2] = ["AStringData.data.gz", "AStringData.data"];

/// The ending of one ODIS object pool's index. A project is ~470 of these.
///
/// `.key` and not `.sd.key`, which is what this first matched on. A pool is
/// named `0.0.0@<PoolID>.<kind>.key`, and `.sd` (service data) is only the
/// commonest of six kinds counted in a real project — `.bv` base variants, `.fg`
/// functional groups, `.pr` protocols, `.cp` com params, `.vi` vehicle info. A
/// project with no `.sd` pool at all cannot be ruled out, and turning a real one
/// away at the door is the exact failure this recognition exists to prevent.
///
/// It is loose on its own — plenty of things end in `.key` — which is why it is
/// never asked on its own: a directory is a project when it has [`ODIS_STRINGS`]
/// **and** one of these, and neither half is evidence by itself.
const ODIS_POOL: &str = ".key";

/// What `setup` was told to learn this car from.
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Source {
	Odis { dir: PathBuf },
	DownloadOdis { id: String },
	Vcds { dir: PathBuf },
	DownloadVcds,
}

/// What a directory looks like from the outside, before anything parses it.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Look {
	Vcds,
	Odis,
}

impl Look {
	/// The other one. There are two, and every refusal that names one has to be
	/// able to name the other.
	fn other(self) -> Look {
		match self {
			Look::Vcds => Look::Odis,
			Look::Odis => Look::Vcds,
		}
	}

	/// The noun, with the article a sentence needs in front of it.
	fn named(self) -> &'static str {
		match self {
			Look::Vcds => "a VCDS installation",
			Look::Odis => "an ODIS project",
		}
	}

	/// How to recognise one, in the words its own refusals use.
	fn expected(self) -> &'static str {
		match self {
			Look::Vcds => "a VCDS installation is the folder holding `Labels/` and `UDS_EV/`",
			Look::Odis => "an extracted ODIS project is the folder holding `AStringData.data.gz` and the `<pool>.key` files (or its `.zip` archive)",
		}
	}

	/// The question asked to get the directory.
	fn question(self) -> &'static str {
		match self {
			Look::Vcds => "Where is the VCDS installation?",
			Look::Odis => "Where is the ODIS project?",
		}
	}

	fn source(self, dir: PathBuf) -> Source {
		match self {
			Look::Vcds => Source::Vcds { dir },
			Look::Odis => Source::Odis { dir },
		}
	}
}

/// What the menu asks.
const QUESTION: &str = "What should vagcan learn this car from?";

/// What an empty line does at a directory question reached from [`QUESTION`].
const BACK: &str = "goes back to the menu";

/// The four ways in, the one that can finish the job first.
///
/// Split out from [`choose`] so the copy can be measured: a detail line one
/// column too long is silently cut to `…` by the renderer, and one version of
/// the ODIS line lost the words that said why anyone would pick it. Eighty
/// columns is the terminal to write for — see the test.
///
/// Each detail does two jobs in under sixty columns: say how to recognise the
/// thing, and say what picking it gets you.
fn options<'a>() -> [Item<'a>; 5] {
	MENU.map(|(label, detail, _)| Item { label, detail })
}

/// What picking a row does.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Pick {
	/// Ask for a directory of this kind.
	Dir(Look),
	/// Fetch a hosted ODIS project archive first; it is read directly as an ODIS source.
	DownloadOdis,
	/// Fetch an installation first; it is read as one afterwards.
	Download,
	/// Ask for an ODIS project, then for somewhere to get the wording.
	OdisAndNames,
}

/// The menu as one table: the label, the line under it, and what picking it
/// does.
///
/// One table rather than a list of items beside a `match` on row numbers. The
/// order has been reversed once and grown once, and a reorder that moves the
/// copy without moving the outcome is the worst kind of silent: every row still
/// works, and every row does the wrong thing.
///
/// **What the two lines about sources may and may not claim.** An ODIS project
/// carries the channels, the scalings *and* the fault codes with their text in
/// the clear; the loader for the last of those is still being written, which is
/// a limit of this build and not a property of the format, so no line here says
/// VCDS is needed for fault names. A VCDS installation carries wording and
/// fault text, and the channels of a car's units through its registry
/// `RM.rod` — where ODIS covers every variant, and a VCDS file of a shifted
/// unit cannot be opened at all — so its line says what it is *for*, which is
/// a car no ODIS project covers, and the pair's line says which one leads.
const MENU: [(&str, &str, Pick); 5] = [
	("ODIS + VCDS", "index both (independent; ODIS default, --source vcds)", Pick::OdisAndNames),
	(
		"ODIS project",
		"folder or .zip (SK37X) — what to read, how to scale it",
		Pick::Dir(Look::Odis),
	),
	("Download ODIS", "fetch a platform project (SK/VW/AU 37X, 38X)", Pick::DownloadOdis),
	(
		"VCDS installation",
		"Labels/ and UDS_EV/ — when no ODIS project covers the car",
		Pick::Dir(Look::Vcds),
	),
	("Download VCDS", "fetch English VCDS files, about 85 MB, and read them", Pick::Download),
];

/// What the ODIS download menu asks.
const ODIS_DOWNLOAD_QUESTION: &str = "Which ODIS project to download?";

fn odis_download_options() -> Vec<Item<'static>> {
	super::vendor::HOSTED_ODIS.iter().map(|&(label, detail)| Item { label, detail }).collect()
}

/// What the second question asks, once an ODIS project is in hand.
///
/// Not "where should the names come from": an ODIS channel keeps ODIS's
/// phrasing whatever is added beside it — the VCDS↔ODIS name join is written,
/// not read — so offering VCDS as the names' source promised a choice that
/// changes nothing. What a VCDS installation adds is fault text and the
/// channels ODIS lacks.
const NAMES_QUESTION: &str = "Add a VCDS installation as well?";

/// What answering the second question does.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum Wording {
	Point,
	Download,
	Skip,
}

/// The second menu: the VCDS installation to add beside the ODIS project.
///
/// **Skipping is a real answer and it is on the list.** A project holding the
/// ODIS project alone is valid and useful — everything it describes reads and
/// scales — so abandoning here must land on that rather than on a failed
/// `setup`. Offering
/// the download here too, rather than sending somebody back to the first menu
/// for it, is the same argument: they have already answered the expensive
/// question.
const NAMES_MENU: [(&str, &str, Wording); 3] = [
	("VCDS installation", "point at one — independent source (--source vcds)", Wording::Point),
	("Download VCDS", "fetch English VCDS files, about 85 MB", Wording::Download),
	("Skip VCDS", "the ODIS project alone", Wording::Skip),
];

/// Where the wording comes from, or `None` for none.
fn names_options<'a>() -> [Item<'a>; 3] {
	NAMES_MENU.map(|(label, detail, _)| Item { label, detail })
}

/// The ways to answer a path question.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
enum How {
	/// The operating system's own folder chooser.
	Dialog,
	/// The operating system's own file chooser (for ODIS `.zip` archives).
	ZipDialog,
	/// A line of text: typed, pasted, or a folder/archive dropped on the terminal.
	Type,
	/// Fetch a hosted ODIS project (offered inside `ODIS + VCDS`).
	DownloadOdis,
}

/// How to answer for a VCDS installation folder.
const HOW_MENU: [(&str, &str, How); 2] = [
	("Choose the folder in a dialog", "opens your system's folder chooser", How::Dialog),
	("Type the path", "drag it into this window, or paste it", How::Type),
];

/// How to answer for an ODIS project (folder or `.zip` archive).
const ODIS_HOW_MENU: [(&str, &str, How); 3] = [
	("Choose the folder in a dialog", "opens your system's folder chooser", How::Dialog),
	("Choose a .zip in a dialog", "opens your system's .zip file chooser", How::ZipDialog),
	("Type the path", "drag a folder or .zip here, or paste it", How::Type),
];

/// How to answer for an ODIS project inside `ODIS + VCDS` (adds hosted download).
const ODIS_PAIR_HOW_MENU: [(&str, &str, How); 4] = [
	("Choose the folder in a dialog", "opens your system's folder chooser", How::Dialog),
	("Choose a .zip in a dialog", "opens your system's .zip file chooser", How::ZipDialog),
	("Type the path", "drag a folder or .zip here, or paste it", How::Type),
	("Download an ODIS project", "fetch a hosted SK/VW/AU 37X/38X archive", How::DownloadOdis),
];

/// The choices for `want`, as the menu draws them.
fn how_entries(want: Look, allow_download: bool) -> &'static [(&'static str, &'static str, How)] {
	match (want, allow_download) {
		(Look::Odis, true) => &ODIS_PAIR_HOW_MENU,
		(Look::Odis, false) => &ODIS_HOW_MENU,
		(Look::Vcds, _) => &HOW_MENU,
	}
}

fn how_options(want: Look, allow_download: bool) -> Vec<Item<'static>> {
	how_entries(want, allow_download)
		.iter()
		.map(|&(label, detail, _)| Item { label, detail })
		.collect()
}

/// The system folder/file chooser, behind a seam.
///
/// Given a title, returns the picked folder (or `.zip` file for ODIS) — or `None`,
/// which is a cancel and a machine with no display alike, since neither produced a
/// path and neither is an error.
///
/// It is a trait for the reason [`Asker`] is one: a test that opened a real
/// panel would wait forever on a machine nobody is sitting at, and CI is
/// exactly that machine. The tests pass a closure; [`super::run`] passes
/// [`NativeDialog`].
pub trait Dialog {
	fn folder(&mut self, title: &str) -> Option<PathBuf>;
	fn file(&mut self, _title: &str) -> Option<PathBuf> {
		None
	}
}

/// Any closure of the right shape is a folder dialog.
impl<F: FnMut(&str) -> Option<PathBuf>> Dialog for F {
	fn folder(&mut self, title: &str) -> Option<PathBuf> {
		self(title)
	}
}

/// The operating system's own folder and file chooser: `NSOpenPanel` on macOS,
/// the XDG portal on Linux, `IFileDialog` on Windows.
///
/// **Must be called on the main thread** (see [`super::run`]): AppKit refuses to
/// run a modal panel anywhere else.
pub struct NativeDialog;

impl Dialog for NativeDialog {
	fn folder(&mut self, title: &str) -> Option<PathBuf> {
		rfd::FileDialog::new().set_title(title).pick_folder()
	}

	fn file(&mut self, title: &str) -> Option<PathBuf> {
		rfd::FileDialog::new()
			.set_title(title)
			.add_filter("ODIS project archive", &["zip"])
			.pick_file()
	}
}

/// A dialog that opens nothing and hands nothing back.
///
/// **No test may open a real panel**, here or in [`super`]'s: a modal window on
/// a machine nobody is sitting at is a test run that never finishes. This is
/// what stands in for one wherever the flow under test types its path instead —
/// and it is also, exactly, the machine with no display, which is why it needs
/// no window to be tested against either.
#[cfg(test)]
pub(crate) fn no_dialog() -> impl Dialog {
	|_: &str| -> Option<PathBuf> { None }
}

/// What `setup` was told to read, whole.
///
/// Two fields because one option needs two inputs. `source` is what the run is
/// *about* — the structure, and the thing the project is named after; `names`
/// is where the human wording for those channels comes from, when it comes from
/// somewhere else. `names` is only ever a VCDS source: an ODIS project already
/// names its own channels, and nothing else supplies wording at all.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Choice {
	pub source: Source,
	pub names: Option<Source>,
}

impl Choice {
	/// A source on its own, which is three of the four rows and every path
	/// given on the command line.
	fn only(source: Source) -> Choice {
		Choice { source, names: None }
	}

	/// The "Download VCDS" row, without the menu it is a row of.
	///
	/// The one answer this module can give that nobody has to be asked for: a
	/// caller that already has a `yes` in hand (`setup::Options::download`)
	/// hands it in here rather than re-asking a question it has the answer to.
	/// Built here and not out of the enum directly so the download keeps
	/// arriving as a [`Choice`] — [`super::fetched`] resolves it into the
	/// installation it fetched, whichever of the three asked for it.
	pub fn download() -> Choice {
		Choice::only(Source::DownloadVcds)
	}

	/// Fetch one hosted ODIS project by id (`vagcan setup --download <PROJECT>`).
	pub fn download_odis(id: impl Into<String>) -> Choice {
		Choice::only(Source::DownloadOdis { id: id.into() })
	}
}

/// Run the picker.
///
/// `preselected` is the path `setup` was given on the command line. It skips
/// the menu *and* the question of which kind it is: the folder itself says,
/// and asking somebody to classify a directory they are pointing straight at
/// would be a question with a knowable answer.
///
/// `None` means the person left without choosing, which is a successful,
/// zero-exit outcome — the same rule `setup`'s download prompt already follows.
/// Only quitting the *menu* means that.
///
/// **The menu is a loop, because [`ask_for`] promises it is.** That question
/// says "an empty line goes back", and it used to end the command instead —
/// which is worst for the reader it is most for: somebody who took the
/// recommended row, then found they have no ODIS project and wanted the row
/// below it. Backing out of a directory question now lands on the menu it was
/// reached from.
///
/// It cannot spin: [`Asker::ask`] has no default to fall back on. `Console`
/// refuses outright without a terminal, and `Scripted` fails when the script
/// runs out, so every asker leaves this loop rather than feeding it.
pub fn choose(io: &mut impl Asker, dialog: &mut impl Dialog, preselected: Option<&str>) -> Result<Option<Choice>> {
	if let Some(given) = preselected {
		return Ok(Some(Choice::only(given_path(given)?)));
	}
	loop {
		let Some(row) = io.ask(QUESTION, &options(), 0)? else {
			return Ok(None);
		};
		let picked = match MENU.get(row).map(|(_, _, pick)| *pick) {
			Some(Pick::OdisAndNames) => odis_and_names(io, dialog)?,
			Some(Pick::Dir(look)) => ask_for(io, dialog, look, BACK, false)?.map(Choice::only),
			Some(Pick::DownloadOdis) => ask_odis_download(io)?.map(Choice::only),
			Some(Pick::Download) => Some(Choice::only(Source::DownloadVcds)),
			// An asker that named a row outside the menu has named nothing.
			// Nobody chose anything, which is the same answer as leaving.
			None => return Ok(None),
		};
		if picked.is_some() {
			return Ok(picked);
		}
	}
}

/// Said at `-v` when the second question was skipped: what the project holds, and
/// how to add the other source later.
const NO_VCDS: &str = "no VCDS installation: the project holds the ODIS project alone; another `vagcan setup` adds one";

/// The recommended row: an ODIS project, then somewhere to get the wording.
///
/// **The ODIS project is asked for first**, and the order is not arbitrary.
/// It is the source the run is *about*: it decides what can be read at all,
/// and it is what the project is named after (spec §4.1), so the run has no
/// identity until it is answered. Asking for the installation first would be
/// asking somebody to furnish the wording for channels that may turn out not
/// to be there.
///
/// **Giving up on the second question is not giving up on the run.** An empty
/// answer at the first question backs out to the menu, because nothing has been
/// decided yet; abandoning the second lands on the ODIS project alone,
/// which is exactly what the row below this one would have produced. The ODIS
/// project alone reads and scales everything it describes, so a half-finished
/// pair is a smaller result, never a failed `setup`.
fn odis_and_names(io: &mut impl Asker, dialog: &mut impl Dialog) -> Result<Option<Choice>> {
	let Some(source) = ask_for(io, dialog, Look::Odis, BACK, true)? else {
		return Ok(None);
	};
	// Quitting the second menu is the same answer as skipping it, and lands in
	// the same place rather than returning early — an early return here skipped
	// the line below that says what was given up, which is the one thing
	// somebody who changed their mind needs to read.
	let names = match io.ask(NAMES_QUESTION, &names_options(), 0)? {
		Some(row) => match NAMES_MENU.get(row).map(|(_, _, wording)| *wording) {
			Some(Wording::Point) => ask_for(io, dialog, Look::Vcds, "skips this and keeps the ODIS project alone", false)?,
			Some(Wording::Download) => Some(Source::DownloadVcds),
			// A row outside the menu names nothing, which is no wording either.
			Some(Wording::Skip) | None => None,
		},
		None => None,
	};
	if names.is_none() {
		// What was given up, at `-v`: the closing table shows the ODIS rows alone.
		vag_cli_core::note!("{NO_VCDS}");
	}
	Ok(Some(Choice { source, names }))
}

/// Ask which hosted ODIS project to fetch; quitting returns `None` to go back to the menu.
fn ask_odis_download(io: &mut impl Asker) -> Result<Option<Source>> {
	let items = odis_download_options();
	let Some(row) = io.ask(ODIS_DOWNLOAD_QUESTION, &items, 0)? else {
		return Ok(None);
	};
	Ok(
		super::vendor::HOSTED_ODIS
			.get(row)
			.map(|&(id, _)| Source::DownloadOdis { id: id.to_string() }),
	)
}

/// Ask for the directory of a kind already chosen, until it is one or the
/// person gives up.
///
/// `back` finishes the sentence "an empty line …", and it is a parameter
/// because the answer differs: a directory reached from the menu goes back to
/// it ([`choose`] loops), while the wording folder is optional and skipping it
/// carries the run on. One function saying two true things beats one sentence
/// that is wrong at one of the two call sites.
///
/// **The two ways to answer are a menu, not a hidden key.** This asked for a
/// typed path and nothing else, and the reason it could is that the path is
/// usually already in the person's hands — every file manager copies one, and
/// dropping a folder on a terminal pastes it ([`expand`] is what makes that
/// paste work). That is still true and still the second row; what it is not is
/// the *only* way, and somebody who would rather point at the folder had no way
/// to say so. So the question is asked twice over: [`HOW_MENU`] first — which
/// is the same [`Asker::ask`] the source menu uses, so there is one kind of
/// question in this command rather than two — and then either the system's own
/// folder chooser or the line prompt.
///
/// Not [`crate::ui::picker::pick_path`], which is this tool's own list widget:
/// it descends a *fixed* number of levels from a *fixed* root, which is right
/// for `~/.vagcan/cars/<vin>/measures` and wrong here, where neither the root
/// nor the depth of an installation is knowable (`/Applications/VCDS`,
/// `~/Downloads/SK37X`, an external disk). The dialog has no such root: it is
/// the one the operating system already opens on the folder they last used.
fn ask_for(io: &mut impl Asker, dialog: &mut impl Dialog, want: Look, back: &str, allow_download: bool) -> Result<Option<Source>> {
	// Said before the menu because the menu's own legend can only offer `q`,
	// and what `q` costs is the thing worth knowing before pressing it.
	io.say(&format!("Leaving without a folder {back}."))?;
	let entries = how_entries(want, allow_download);
	let items = how_options(want, allow_download);
	let Some(row) = io.ask(want.question(), &items, 0)? else {
		return Ok(None);
	};
	match entries.get(row).map(|(_, _, how)| *how) {
		Some(How::Dialog) => {
			if let Some(source) = from_dialog(io, dialog, want, false)? {
				return Ok(Some(source));
			}
			io.say("No folder came back from the dialog: type the path.")?;
		}
		Some(How::ZipDialog) => {
			if let Some(source) = from_dialog(io, dialog, want, true)? {
				return Ok(Some(source));
			}
			io.say("No file came back from the dialog: type the path.")?;
		}
		Some(How::DownloadOdis) => return ask_odis_download(io),
		Some(How::Type) | None => {}
	}
	// A row outside the menu names nothing, and typing is the way that works
	// everywhere — so it is what a nonsense answer lands on.
	typed_path(io, want, back)
}

/// The folder or archive as the system's own chooser hands it over.
///
/// Loops for the same reason [`typed_path`] does: a path that is not the kind
/// being asked for is a thing to correct, and the correction is another go at
/// the same panel. Cancelling is the way out, and it is not a refusal of the
/// whole question — the caller offers the prompt afterwards.
fn from_dialog(io: &mut impl Asker, dialog: &mut impl Dialog, want: Look, pick_file: bool) -> Result<Option<Source>> {
	loop {
		// The panel is titled with the question it is answering, so a window
		// that appears over the terminal still says which source it wants.
		let picked = match pick_file {
			true => dialog.file(want.question()),
			false => dialog.folder(want.question()),
		};
		let Some(dir) = picked else {
			return Ok(None);
		};
		if identify(&dir) == Some(want) {
			return Ok(Some(want.source(dir)));
		}
		io.say(&refused(&dir, want))?;
	}
}

/// The folder or archive as a person types, pastes or drops it.
fn typed_path(io: &mut impl Asker, want: Look, back: &str) -> Result<Option<Source>> {
	let noun = match want {
		Look::Odis => "folder or .zip",
		Look::Vcds => "folder",
	};
	io.say(&format!("Drag the {noun} here or paste its path; an empty line {back}."))?;
	loop {
		let typed = io.line(want.question(), "")?;
		if typed.trim().is_empty() {
			return Ok(None);
		}
		let dir = expand(&typed);
		if identify(&dir) == Some(want) {
			return Ok(Some(want.source(dir)));
		}
		// Said, not returned: a wrong folder is a thing to correct, and ending
		// the command over it would cost the person the menu as well.
		io.say(&refused(&dir, want))?;
	}
}

/// The path `setup` was given, read for what it is.
///
/// An error here rather than a question: a path on the command line is a
/// statement, and the run that made it cannot be talked out of it.
fn given_path(given: &str) -> Result<Source> {
	let dir = expand(given);
	match identify(&dir) {
		Some(look) => Ok(look.source(dir)),
		None => Err(unrecognised(&dir)),
	}
}

/// Which of the two a directory is, if either.
///
/// Order matters only in that the two tests are exclusive in practice: nothing
/// holds both a `UDS_EV/` and an ODIS string pool.
fn identify(dir: &Path) -> Option<Look> {
	if vag_data_labels::odis::is_archive(dir) {
		return Some(Look::Odis);
	}
	if !dir.is_dir() {
		return None;
	}
	if dir.join(super::ODX_DIR).is_dir() {
		return Some(Look::Vcds);
	}
	if ODIS_STRINGS.iter().any(|name| dir.join(name).is_file()) && has_pool(dir) {
		return Some(Look::Odis);
	}
	None
}

/// Whether a directory holds at least one ODIS object pool.
///
/// The string pool alone is not enough: a folder holding only
/// `AStringData.data.gz` is half an extraction, and accepting it would send
/// `vag_data_labels::odis` looking for objects that are not there.
fn has_pool(dir: &Path) -> bool {
	let Ok(listing) = std::fs::read_dir(dir) else { return false };
	listing.flatten().any(|entry| entry.file_name().to_string_lossy().ends_with(ODIS_POOL))
}

/// A directory near the one that was given which *is* one of the two.
#[derive(Debug)]
enum Near {
	/// The given directory is inside this one — they pointed too deep.
	Above(PathBuf, Look),
	/// This one is inside the given directory — they pointed too shallow.
	Inside(PathBuf, Look),
}

/// How far up and how many entries down to look for what they meant.
///
/// Both bounded: an unbounded walk of `/` would stat a filesystem to answer a
/// question about one typo.
const LOOK_UP: usize = 3;
const LOOK_IN: usize = 200;

/// What they probably meant, if anything nearby is one of the two.
///
/// `want` first when there is one, because the kind they picked is the kind
/// they are looking for; the other kind afterwards, because "that is the other
/// one" is still an answer they can act on. With no `want` — a path given on
/// the command line, which says nothing about which was meant — the ODIS
/// project is looked for first, the same order the menu offers them in.
fn nearby(dir: &Path, want: Option<Look>) -> Option<Near> {
	let order = match want {
		Some(look) => [look, look.other()],
		None => [Look::Odis, Look::Vcds],
	};
	for kind in order {
		if let Some(above) = dir.ancestors().skip(1).take(LOOK_UP).find(|up| identify(up) == Some(kind)) {
			return Some(Near::Above(above.to_path_buf(), kind));
		}
		if let Some(inside) = children(dir).into_iter().find(|child| identify(child) == Some(kind)) {
			return Some(Near::Inside(inside, kind));
		}
	}
	None
}

/// The entries of a directory, in name order and bounded.
///
/// Sorted so that a directory holding two candidates names the same one twice
/// rather than whichever the filesystem happened to hand over first.
fn children(dir: &Path) -> Vec<PathBuf> {
	let Ok(listing) = std::fs::read_dir(dir) else { return Vec::new() };
	let mut paths: Vec<PathBuf> = listing.flatten().take(LOOK_IN).map(|entry| entry.path()).collect();
	paths.sort();
	paths
}

/// Why this directory is not the one, and which one probably is — cargo's shape: one
/// short line of what is wrong, a blank line, then `help:` lines, each one action.
///
/// The `help:` that says what the right thing looks like is unconditional: a refusal
/// that only guesses leaves anybody it guessed wrong about with nothing.
fn refused(dir: &Path, want: Look) -> String {
	let shown = dir.display();
	// Being *the other kind* is a complete answer on its own, and a hint after it
	// would only point back at the folder already named.
	if let Some(other) = identify(dir) {
		return format!(
			"{shown} is {}, not {}\n\nhelp: go back and pick {} instead, or give {} here\nhelp: {}",
			other.named(),
			want.named(),
			other.named(),
			want.named(),
			want.expected()
		);
	}
	let mut helps = hint(dir, Some(want));
	helps.push(format!("help: {}", want.expected()));
	format!(
		"{}\n\n{}",
		what_is_there(dir, &format!("{shown} is not {}", want.named())),
		helps.join("\n")
	)
}

/// What is at a path that is not the source wanted, as the first line of a refusal:
/// nothing, a file, or a folder that is neither (`otherwise`).
fn what_is_there(dir: &Path, otherwise: &str) -> String {
	match (dir.exists(), dir.is_dir()) {
		(false, _) => format!("{} is not a directory", dir.display()),
		(true, false) => format!("{} is a file, not a folder", dir.display()),
		(true, true) => otherwise.to_string(),
	}
}

/// The "did you mean" `help:` lines of a refusal: a typo one edit away, an archive to
/// unpack, the source above or inside the folder. None when there is no guess.
fn hint(dir: &Path, want: Option<Look>) -> Vec<String> {
	let mut out = Vec::new();
	if !dir.exists()
		&& let Some(meant) = misspelt(dir)
	{
		out.push(format!("help: did you mean `{}`?", meant.display()));
	}
	if dir.is_file() {
		let note = match want {
			Some(Look::Odis) => "help: pass an ODIS project `.zip` archive or an extracted ODIS project folder",
			Some(Look::Vcds) => "help: a VCDS archive must be unpacked first: give the folder it unpacks to",
			None => "help: ODIS `.zip` archives work directly; a VCDS archive must be unpacked first",
		};
		out.push(note.to_string());
	}
	match nearby(dir, want) {
		Some(Near::Above(path, look)) if want.is_none_or(|w| w == look) => {
			out.push(format!("help: it is inside {}, which is one: give `{}`", path.display(), path.display()))
		}
		Some(Near::Above(path, look)) => out.push(format!(
			"help: it is inside {}, which is {} rather than what was picked",
			path.display(),
			look.named()
		)),
		Some(Near::Inside(path, look)) if want.is_none_or(|w| w == look) => out.push(format!("help: it holds one: give `{}`", path.display())),
		Some(Near::Inside(path, look)) => out.push(format!("help: it holds {}, which is {}", path.display(), look.named())),
		None => {}
	}
	out
}

/// The existing path one typo away from a missing one, if exactly one is.
///
/// Only the first missing component is corrected, against the directories
/// beside it; the components after it are kept as typed. A guess that does not
/// exist, or two equally close guesses, is no guess.
fn misspelt(dir: &Path) -> Option<PathBuf> {
	let found = dir.ancestors().skip(1).find(|up| up.exists())?;
	let mut rest = dir.strip_prefix(found).ok()?.components();
	let typed = rest.next()?.as_os_str().to_string_lossy().to_lowercase();
	let length = typed.chars().count();
	let mut best: Option<(usize, PathBuf)> = None;
	let mut tied = false;
	for sibling in children(found).into_iter().filter(|child| child.is_dir()) {
		let Some(name) = sibling.file_name() else { continue };
		let distance = edit_distance(&typed, &name.to_string_lossy().to_lowercase());
		// Close in absolute terms and relative to the name: two edits turn any
		// three-letter name into any other.
		if distance > 2 || distance * 3 > length {
			continue;
		}
		match &best {
			Some((least, _)) if distance > *least => {}
			Some((least, _)) if distance == *least => tied = true,
			_ => {
				best = Some((distance, sibling));
				tied = false;
			}
		}
	}
	let (_, sibling) = best.filter(|_| !tied)?;
	let meant = sibling.join(rest.as_path());
	meant.exists().then_some(meant)
}

/// Levenshtein distance over characters: insertions, deletions, substitutions.
fn edit_distance(a: &str, b: &str) -> usize {
	let b: Vec<char> = b.chars().collect();
	let mut row: Vec<usize> = (0..=b.len()).collect();
	for (i, ca) in a.chars().enumerate() {
		let mut diagonal = row[0];
		row[0] = i + 1;
		for (j, cb) in b.iter().enumerate() {
			let above = row[j + 1];
			row[j + 1] = (above + 1).min(row[j] + 1).min(diagonal + usize::from(ca != *cb));
			diagonal = above;
		}
	}
	row[b.len()]
}

/// A path given on the command line that is neither of the two.
///
/// Names both shapes, because nothing was picked and so nothing says which one they
/// were after, and the way in that needs no folder at all.
fn unrecognised(dir: &Path) -> anyhow::Error {
	use vag_cli_core::report::Advice as _;
	let head = what_is_there(dir, &format!("{} is neither an ODIS project nor a VCDS installation", dir.display()));
	let mut err = anyhow::anyhow!("{head}");
	for help in hint(dir, None) {
		err = err.help(help.trim_start_matches("help: ").to_string());
	}
	err
		.help("give a VCDS installation (holds `Labels/` and `UDS_EV/`) or an ODIS project (folder or `.zip`)")
		.help("run `vagcan setup` with no path to pick one, or `vagcan setup --download <PROJECT>`")
}

/// A path as a person hands one over.
///
/// Three things happen to it, and each of them is somebody's ordinary paste:
/// a folder dropped on a terminal arrives backslash-escaped, one copied out of
/// a file manager arrives quoted, and one typed by hand arrives with a `~` that
/// no process expands for itself. Getting any of those wrong produces "there is
/// nothing at that path" about a path that is plainly there.
///
/// `~user` is deliberately left alone: this tool does not know where somebody
/// else's home directory is, and a guess would name a path nobody meant.
fn expand(typed: &str) -> PathBuf {
	let trimmed = typed.trim();
	let (bare, quoted) = match unquoted(trimmed) {
		Some(inner) => (inner, true),
		None => (trimmed, false),
	};
	// Inside quotes a backslash is a backslash; outside them it is the terminal
	// escaping the character after it.
	let text = match quoted {
		true => bare.to_string(),
		false => unescape(bare),
	};
	let Some(home) = dirs::home_dir() else { return PathBuf::from(text) };
	match text.strip_prefix('~') {
		Some("") => home,
		Some(rest) => match rest.strip_prefix('/') {
			Some(under) => home.join(under),
			// `~someone/else` — not ours to resolve.
			None => PathBuf::from(text),
		},
		None => PathBuf::from(text),
	}
}

/// What is inside a matched pair of quotes, if the whole string is one.
fn unquoted(text: &str) -> Option<&str> {
	for quote in ['"', '\''] {
		if text.len() >= 2 && text.starts_with(quote) && text.ends_with(quote) {
			return Some(&text[1..text.len() - 1]);
		}
	}
	None
}

/// A backslash before a character means the character.
fn unescape(text: &str) -> String {
	let mut out = String::with_capacity(text.len());
	let mut chars = text.chars();
	while let Some(c) = chars.next() {
		match c {
			'\\' => out.extend(chars.next()),
			c => out.push(c),
		}
	}
	out
}

/// Ask what to call this project.
///
/// Returns the ODIS folder name unasked when the source is ODIS (spec §4.1) —
/// that string is already the identifier VW's own tooling uses, and asking
/// would invite a second name for one project. Asks otherwise, because D3 leaves a
/// VCDS-only project with nothing to derive a name from.
///
/// `asks` is whether there is a terminal to ask at. Without one nothing is said
/// and the default is taken: the lines that introduce the question belong with
/// it, and a name list printed above a question that never comes is a stray line.
/// [`Named::unasked`] says the default was taken that way, so the caller's one
/// `project` line can say so at level 0 — a project name that appears nowhere is
/// a directory somebody finds later with no idea how it got there.
///
/// **The folder name is the fallback, not the authority.** A project names
/// itself inside, in `index.xml`'s `<CATALOG><SHORT-NAME>`, and that survives
/// what an unzip does to a folder — `SK37X (1)` on disk is still `SK37X` in
/// there. `vag_data_labels::odis::Project::id()` is what reads it, and this question is
/// asked *before* a project is opened, so it cannot. Two consequences the caller
/// owns: prefer `Project::id()` over this answer once the project is open, and
/// do not create the directory under this name until they have been compared —
/// a store at `SK37X-1` holding data that calls itself `SK37X` is one platform in
/// two places. Nothing here reads `index.xml` itself: one rule with two
/// implementations that can disagree is worse than one that is asked twice.
/// What landing on the name means — new, added, read again — is the closing
/// summary's to say ([`landing`]).
pub fn project_id(io: &mut impl Asker, asks: bool, source: &Source, existing: &[String]) -> Result<Named> {
	let folder = match source {
		Source::Odis { dir } if dir.is_file() => dir.file_stem().map(|name| name.to_string_lossy().into_owned()),
		Source::Odis { dir } => dir.file_name().map(|name| name.to_string_lossy().into_owned()),
		_ => None,
	};
	// A folder that is already a usable name is the answer. One that is not —
	// "SK 37X (copy)" out of an unzip — still knows what it wants to be called,
	// so it is offered as the default rather than thrown away.
	if let Some(name) = &folder
		&& why_not(name).is_none()
	{
		return Ok(Named {
			id: name.clone(),
			unasked: false,
		});
	}
	let default = match (folder.as_deref().map(clean), existing) {
		// The ODIS folder name, cleaned into something a directory can be
		// called.
		(Some(cleaned), _) if !cleaned.is_empty() => cleaned,
		// One project already here is almost certainly this car: a second VCDS
		// build on one laptop is a different build, not a different platform —
		// and a platform is what a project is, so even a genuinely different car
		// usually belongs in the same one. Offering `default` beside it would
		// split one platform in two for the price of one keystroke.
		(_, [only]) => only.clone(),
		_ => DEFAULT_ID.to_string(),
	};
	// No terminal: the default, and nothing said here — every line below belongs
	// with the question.
	if !asks {
		return Ok(Named { id: default, unasked: true });
	}
	// A default that appears out of nowhere is worse than no default: somebody
	// shown `[SK-37X-copy]` with no explanation cannot tell whether the tool
	// read it somewhere or invented it.
	if let Some(name) = &folder
		&& name != &default
	{
		io.say(&format!("The folder `{name}` cannot be a project name; `{default}` can."))?;
	}
	if !existing.is_empty() {
		io.say(&format!("Projects already here: {}", existing.join(", ")))?;
	}
	loop {
		let typed = io.line("What should this project be called?", &default)?;
		let id = typed.trim().to_string();
		match why_not(&id) {
			None => return Ok(Named { id, unasked: false }),
			// Asked again rather than refused: a name is one keystroke, and
			// losing the whole run over a slash would be a poor trade.
			// The resolved path goes last because it is the one part whose
			// length is unknown here.
			Some(why) => io.say(&format!(
				"`{id}` cannot be a project name — {why}.\n    \
                 Letters, digits, `-`, `_` and `.` only: it is one folder under {}",
				projects_in()
			))?,
		}
	}
}

/// The name [`project_id`] settled on, and whether it was taken unasked.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Named {
	pub id: String,
	/// The default, taken because there was no terminal to ask at.
	pub unasked: bool,
}

/// Where projects live, in words, for a sentence a person reads.
///
/// **A literal path in printed copy is a promise**, and one has already broken:
/// a path printed after its directory was retired sent somebody on a real car to
/// put a proven row where nothing was looking for it. So it is asked of
/// [`crate::datadir`], which owns the layout, rather than written out here —
/// and falls back to the shape only when there is no home
/// directory to resolve against, which is the one case where naming a real path
/// is impossible rather than merely stale.
fn projects_in() -> String {
	match crate::datadir::projects_dir() {
		Ok(dir) => dir.display().to_string(),
		Err(_) => "~/.vagcan/data/".to_string(),
	}
}

/// What landing on a project means for the source being read.
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Landing {
	/// No such project yet.
	New,
	/// A project that holds other sources, and not this one.
	Adds,
	/// A project that has read this very source before: it is read again, and
	/// what it wrote then is replaced.
	Rereads,
	/// The VCDS store holds another installation, which this one replaces.
	Replaces,
}

/// Which [`Landing`] project `id` is, given the projects on disk and those of
/// them that already record this source.
pub fn landing(id: &str, existing: &[String], rereads: &[String]) -> Landing {
	match (rereads.iter().any(|r| r == id), existing.iter().any(|e| e == id)) {
		(true, _) => Landing::Rereads,
		(false, true) => Landing::Adds,
		(false, false) => Landing::New,
	}
}

/// Why this cannot be a directory under `~/.vagcan/data/`, if it cannot.
fn why_not(id: &str) -> Option<String> {
	if id.is_empty() {
		return Some("a name with nothing in it is not a name".to_string());
	}
	if id == "." || id == ".." {
		return Some(format!("`{id}` already names a folder: the one above, or the one it is in"));
	}
	if id.chars().count() > MAX_ID {
		return Some(format!("it is {} characters, and {MAX_ID} is the most a name may be", id.chars().count()));
	}
	// A separator is the one worth naming first even when something else came
	// earlier in the string: it is the difference between a bad name and a name
	// that is not in the projects folder at all.
	let bad = id
		.chars()
		.find(|c| matches!(c, '/' | '\\'))
		.or_else(|| id.chars().find(|c| !allowed(*c)))?;
	Some(match bad {
		separator @ ('/' | '\\') => format!("`{separator}` would put it somewhere else entirely"),
		' ' => "a space cannot be in a folder name here".to_string(),
		other => format!("`{other}` cannot be in a folder name here"),
	})
}

/// The nearest thing to `text` that could be a directory name.
///
/// Everything a name may not hold becomes a `-`, runs collapse, and the ends
/// are trimmed — so "SK 37X (copy)" offers itself as "SK-37X-copy" rather than
/// being dropped for a `default` that says nothing about the car.
fn clean(text: &str) -> String {
	let mut out = String::with_capacity(text.len());
	for c in text.chars() {
		match allowed(c) {
			true => out.push(c),
			false if !out.ends_with('-') => out.push('-'),
			false => {}
		}
	}
	out.trim_matches(['-', '.']).chars().take(MAX_ID).collect()
}

#[cfg(test)]
mod tests {
	use super::*;
	use crate::ui::menu::{Answer, Scripted};

	/// A stand-in for a VCDS installation: the one directory `setup` recognises
	/// it by, and the one it copies beside it.
	fn vcds(root: &Path) -> PathBuf {
		let dir = root.join("vcds-en");
		std::fs::create_dir_all(dir.join("UDS_EV")).unwrap();
		std::fs::create_dir_all(dir.join("Labels")).unwrap();
		std::fs::write(dir.join("UDS_EV/RD.rod"), b"registry").unwrap();
		std::fs::write(dir.join("Labels/part.lbl"), b"001,1,Engine Speed,,").unwrap();
		dir
	}

	/// A stand-in for an extracted ODIS project: the string pool and one pool
	/// pair, named the way a real one is (`0.0.0@<PoolID>.<kind>.key`).
	/// **No ODIS byte is in this repository** — these are empty files under the
	/// names the real ones use, which is all the picker looks at.
	fn odis(root: &Path, name: &str) -> PathBuf {
		odis_of_kind(root, name, "sd")
	}

	/// The same, with the pool kind named — `sd` service data, `bv` base
	/// variants, `fg` functional groups, `pr` protocols, `cp` com params, `vi`
	/// vehicle info.
	fn odis_of_kind(root: &Path, name: &str, kind: &str) -> PathBuf {
		let dir = root.join(name);
		std::fs::create_dir_all(&dir).unwrap();
		std::fs::write(dir.join("AStringData.data.gz"), b"").unwrap();
		std::fs::write(dir.join(format!("0.0.0@BL_LIBECM.{kind}.key")), b"").unwrap();
		std::fs::write(dir.join(format!("0.0.0@BL_LIBECM.{kind}.db")), b"").unwrap();
		dir
	}

	/// A script, out of one step per question.
	///
	/// A folder question is two answers now — how to answer it, then the answer
	/// — so a step is a `Vec` and a script is the steps flattened. Spelling the
	/// pair out at every call site would bury what each test is actually about.
	fn script(steps: impl IntoIterator<Item = Vec<Answer>>) -> Vec<Answer> {
		steps.into_iter().flatten().collect()
	}

	/// Answer a path question by typing: the row that says so, then the path.
	fn typed(path: &Path) -> Vec<Answer> {
		typed_for(Look::Vcds, path)
	}

	fn typed_odis(path: &Path) -> Vec<Answer> {
		typed_for(Look::Odis, path)
	}

	fn typed_for(want: Look, path: &Path) -> Vec<Answer> {
		vec![how_row_for(want, How::Type), Answer::Type(path.display().to_string())]
	}

	/// Type a path at a question that is *already* asking for one — the second
	/// go after a refusal, which loops inside the prompt and does not ask how
	/// again.
	fn again(path: &Path) -> Vec<Answer> {
		vec![Answer::Type(path.display().to_string())]
	}

	/// Back out of a folder question by leaving its line empty.
	fn empty() -> Vec<Answer> {
		vec![how_row_for(Look::Vcds, How::Type), Answer::Type(String::new())]
	}

	fn empty_odis() -> Vec<Answer> {
		vec![how_row_for(Look::Odis, How::Type), Answer::Type(String::new())]
	}

	/// Leave without answering — `q` at whichever menu is on screen.
	fn quit() -> Vec<Answer> {
		vec![Answer::Quit]
	}

	/// The row a way of answering is on, named rather than numbered.
	fn how_row(how: How) -> Answer {
		how_row_for(Look::Vcds, how)
	}

	fn how_row_for(want: Look, how: How) -> Answer {
		let at = how_entries(want, false)
			.iter()
			.position(|(_, _, offered)| *offered == how)
			.expect("the way of answering is on the menu");
		Answer::Pick(at)
	}

	/// A dialog with its answers written down: what the panel "returned", in
	/// order, and the titles it was asked to show, which come back out to be
	/// asserted against. **It opens no window** — running out of answers is a
	/// cancel, which is what stops every loop in this module.
	fn windows(answers: Vec<Option<PathBuf>>) -> (impl Dialog, std::rc::Rc<std::cell::RefCell<Vec<String>>>) {
		let titles = std::rc::Rc::new(std::cell::RefCell::new(Vec::new()));
		let seen = std::rc::Rc::clone(&titles);
		let mut answers: std::collections::VecDeque<Option<PathBuf>> = answers.into();
		let dialog = move |title: &str| -> Option<PathBuf> {
			seen.borrow_mut().push(title.to_string());
			answers.pop_front().flatten()
		};
		(dialog, titles)
	}

	/// The row a kind is on, so a test says which source it picks rather than
	/// which number. The order has moved once already and should not cost a
	/// test edit when it moves again.
	fn row(look: Look) -> Vec<Answer> {
		let at = MENU
			.iter()
			.position(|(_, _, pick)| *pick == Pick::Dir(look))
			.expect("every kind of source is on the menu");
		vec![Answer::Pick(at)]
	}

	/// The row that fetches an installation rather than pointing at one.
	fn download_row() -> Vec<Answer> {
		let at = MENU
			.iter()
			.position(|(_, _, pick)| *pick == Pick::Download)
			.expect("the download is on the menu");
		vec![Answer::Pick(at)]
	}

	/// How many times the source menu itself has been on screen — the count
	/// that says whether backing out of a folder question landed on it. The
	/// menus in front of the folder questions are in `seen` too, so a bare
	/// length no longer answers this.
	fn menus(io: &Scripted) -> usize {
		io.seen.iter().filter(|(question, _)| question == QUESTION).count()
	}

	#[test]
	fn the_menu_leads_with_the_pair_that_can_finish_the_job() {
		// Reversed once, then grown. The VCDS installation led while ODIS was a
		// second source bolted onto a VCDS-shaped tool, and that stopped
		// applying when the tool was rebuilt around ODIS. What leads now is the
		// two together: ODIS says which identifiers a variant answers and how
		// to scale them, VCDS supplies the wording for the very same rows, and
		// both sides name the same text ids. The pre-highlighted row should be
		// the one that finishes the job most completely.
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let install = vcds(here.path());
		let mut io = Scripted::new(script([
			vec![Answer::Pick(0)],
			typed_odis(&project),
			wording_row(Wording::Point),
			typed(&install),
		]));
		let chosen = choose(&mut io, &mut no_dialog(), None).unwrap().unwrap();
		assert_eq!(chosen.source, Source::Odis { dir: project });
		assert_eq!(chosen.names, Some(Source::Vcds { dir: install }));
		assert_eq!(
			io.seen[0].1.iter().map(|(label, _)| label.as_str()).collect::<Vec<_>>(),
			["ODIS + VCDS", "ODIS project", "Download ODIS", "VCDS installation", "Download VCDS"]
		);
		assert_eq!(io.highlights[0], 0, "and it is the row the highlight starts on");
	}

	/// The row that asks for both, and the row of the second menu that answers
	/// the wording question — named rather than numbered, for the same reason
	/// [`row`] is.
	fn pair_row() -> Vec<Answer> {
		let at = MENU
			.iter()
			.position(|(_, _, pick)| *pick == Pick::OdisAndNames)
			.expect("the pair is on the menu");
		vec![Answer::Pick(at)]
	}

	fn wording_row(which: Wording) -> Vec<Answer> {
		let at = NAMES_MENU
			.iter()
			.position(|(_, _, w)| *w == which)
			.expect("every answer is on the names menu");
		vec![Answer::Pick(at)]
	}

	#[test]
	fn the_recommended_row_asks_for_the_project_first_and_the_wording_after() {
		// The ODIS project decides what can be read at all and is what the
		// project is named after, so it is the question with an answer worth
		// having on its own. Asking for the installation first would be asking
		// somebody to furnish wording for channels that may not be there.
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let install = vcds(here.path());
		let mut io = Scripted::new(script([pair_row(), typed_odis(&project), wording_row(Wording::Point), typed(&install)]));
		let chosen = choose(&mut io, &mut no_dialog(), None).unwrap().unwrap();
		assert_eq!(chosen.source, Source::Odis { dir: project });
		assert_eq!(chosen.names, Some(Source::Vcds { dir: install }));
		let asked: Vec<&str> = io.typed.iter().map(|(question, _)| question.as_str()).collect();
		assert_eq!(asked, ["Where is the ODIS project?", "Where is the VCDS installation?"], "in that order");
	}

	#[test]
	fn the_wording_can_be_downloaded_without_going_back_to_the_first_menu() {
		// They have already answered the expensive question. Sending them back
		// to the top to pick the download would throw that away.
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(script([pair_row(), typed_odis(&project), wording_row(Wording::Download)]));
		let chosen = choose(&mut io, &mut no_dialog(), None).unwrap().unwrap();
		assert_eq!(chosen.source, Source::Odis { dir: project });
		assert_eq!(chosen.names, Some(Source::DownloadVcds));
	}

	#[test]
	fn abandoning_the_wording_leaves_a_project_rather_than_a_failed_run() {
		// The ODIS project alone reads and scales everything it describes. So
		// skipping, quitting the second menu, and leaving its directory question
		// empty are all the same answer, and none of them is a failed `setup`.
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let alone = Some(Choice::only(Source::Odis { dir: project.clone() }));
		for answers in [
			script([pair_row(), typed_odis(&project), wording_row(Wording::Skip)]),
			script([pair_row(), typed_odis(&project), quit()]),
			script([pair_row(), typed_odis(&project), wording_row(Wording::Point), empty()]),
		] {
			let mut io = Scripted::new(answers);
			assert_eq!(choose(&mut io, &mut no_dialog(), None).unwrap(), alone);
		}
		// What was given up is said at `-v`: what that means, and how to add one later.
		assert!(NO_VCDS.contains("ODIS project alone"), "{NO_VCDS}");
		assert!(NO_VCDS.contains("another `vagcan setup` adds one"), "{NO_VCDS}");
	}

	#[test]
	fn leaving_the_first_question_empty_goes_back_to_the_menu_it_came_from() {
		// The whole point of A2: somebody who took the recommended row and then
		// found they own no ODIS project gets the row below it, not an exit.
		let here = tempfile::tempdir().unwrap();
		let install = vcds(here.path());
		let mut io = Scripted::new(script([pair_row(), empty_odis(), row(Look::Vcds), typed(&install)]));
		assert_eq!(
			choose(&mut io, &mut no_dialog(), None).unwrap(),
			Some(Choice::only(Source::Vcds { dir: install }))
		);
		assert_eq!(menus(&io), 2, "the menu came back: {:?}", io.seen);
		assert!(io.all_said().contains("goes back to the menu"), "and it said so: {:?}", io.said);
	}

	#[test]
	fn quitting_the_menu_itself_is_what_still_backs_out_of_the_whole_run() {
		// The loop needs one way out that is not a choice, and this is it.
		let mut io = Scripted::new(quit());
		assert_eq!(choose(&mut io, &mut no_dialog(), None).unwrap(), None);
	}

	#[test]
	fn every_option_of_every_menu_fits_the_terminal_somebody_actually_has() {
		// Three menus now. The how-menu's label is the longest in the command,
		// and its question is whichever folder is being asked for — so it is
		// measured under the longer of the two.
		for (question, items) in [
			(QUESTION, options().to_vec()),
			(NAMES_QUESTION, names_options().to_vec()),
			(ODIS_DOWNLOAD_QUESTION, odis_download_options()),
			(Look::Vcds.question(), how_options(Look::Vcds, false)),
			(Look::Odis.question(), how_options(Look::Odis, false)),
			(Look::Odis.question(), how_options(Look::Odis, true)),
		] {
			let drawn = crate::ui::menu::screen(question, &items, 0, 80);
			let cut: Vec<&String> = drawn.iter().filter(|line| line.contains('…')).collect();
			assert!(cut.is_empty(), "cut off at 80 columns: {cut:?}");
		}
	}

	#[test]
	fn the_row_a_person_picks_is_the_source_that_row_names() {
		// The reorder hazard, pinned. Label, detail and outcome travel together
		// in one table, so moving the copy cannot leave the outcome behind —
		// which would be silent, because every row would still work and every
		// row would do the wrong thing.
		for (label, _, pick) in MENU {
			match pick {
				Pick::OdisAndNames => assert!(label.contains("ODIS") && label.contains("VCDS"), "{label}"),
				Pick::Dir(Look::Odis) => assert!(label.contains("ODIS") && !label.contains("VCDS"), "{label}"),
				Pick::DownloadOdis => assert!(label.contains("Download") && label.contains("ODIS"), "{label}"),
				Pick::Dir(Look::Vcds) => assert!(label.contains("VCDS installation"), "{label}"),
				Pick::Download => assert!(label.contains("Download") && label.contains("VCDS"), "{label}"),
			}
		}
	}

	#[test]
	fn every_option_says_in_its_own_line_what_it_is_and_how_to_recognise_it() {
		// "ODIS project" is two words most owners have never met, so the label
		// cannot carry the offer on its own. Each line has to say both how to
		// recognise the thing and what picking it gets you.
		let mut io = Scripted::new(quit());
		assert_eq!(choose(&mut io, &mut no_dialog(), None).unwrap(), None);
		let menu = io.last_menu();
		assert!(menu.contains("What should vagcan learn this car from?"), "{menu}");
		assert!(menu.contains("Labels/"), "the VCDS line says how to recognise one: {menu}");
		assert!(menu.contains("SK37X"), "the ODIS line shows what one is called: {menu}");
		assert!(menu.contains("85 MB"), "the download says what it costs: {menu}");
		assert!(menu.contains("how to scale it"), "the ODIS line says what only it supplies: {menu}");
		assert!(menu.contains("independent"), "the pair says the sources stay independent: {menu}");
		assert!(menu.contains("no ODIS project covers"), "the VCDS line says what it is for: {menu}");
		assert!(!menu.contains("fault names"), "VCDS is not the only source of those: {menu}");
	}

	#[test]
	fn each_option_leads_to_the_source_it_names() {
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(script([row(Look::Odis), typed_odis(&project)]));
		assert_eq!(
			choose(&mut io, &mut no_dialog(), None).unwrap(),
			Some(Choice::only(Source::Odis { dir: project }))
		);

		// Downloading asks for no directory: there is nothing on disk yet.
		let mut io = Scripted::new(script([download_row()]));
		assert_eq!(choose(&mut io, &mut no_dialog(), None).unwrap(), Some(Choice::only(Source::DownloadVcds)));
		assert!(io.typed.is_empty(), "nothing was asked for: {:?}", io.typed);
	}

	#[test]
	fn an_empty_line_at_the_directory_re_asks_the_menu_rather_than_leaving() {
		let mut io = Scripted::new(script([row(Look::Vcds), empty(), quit()]));
		assert_eq!(choose(&mut io, &mut no_dialog(), None).unwrap(), None);
		assert_eq!(menus(&io), 2, "it went back before anybody quit: {:?}", io.seen);
	}

	#[test]
	fn a_folder_is_asked_for_two_ways_and_the_dialog_is_the_one_offered_first() {
		// The owner's wish, pinned: a choice between a chooser and a typed
		// path, made the way every other choice in this command is made — the
		// same menu, not a key hidden inside the prompt.
		let mut io = Scripted::new(script([row(Look::Odis), quit(), quit()]));
		choose(&mut io, &mut no_dialog(), None).unwrap();
		let (question, offered) = &io.seen[1];
		assert_eq!(question, "Where is the ODIS project?", "the menu asks the question itself");
		assert_eq!(
			offered.iter().map(|(label, _)| label.as_str()).collect::<Vec<_>>(),
			["Choose the folder in a dialog", "Choose a .zip in a dialog", "Type the path"]
		);
		assert_eq!(io.highlights[1], 0, "and the dialog is where the highlight starts");
		assert!(offered[2].1.contains("drag"), "typing still says a dropped folder/zip works: {offered:?}");
	}

	#[test]
	fn the_two_ways_line_up_under_one_another_despite_the_longer_label() {
		// "Choose the folder in a dialog" is 29 columns, the widest label in
		// this command, and the renderer pads labels only up to a cap. A cap
		// under 29 sets these two details five columns apart, and two sentences
		// at two indents read as two unrelated things.
		let drawn = crate::ui::menu::screen(Look::Odis.question(), &how_options(Look::Odis, false), 0, 80);
		let at: Vec<usize> = drawn[1..4]
			.iter()
			.map(|line| {
				// The highlighted row carries escape bytes that take no columns.
				let plain = line
					.replace(&crossterm::style::Attribute::Reverse.to_string(), "")
					.replace(&crossterm::style::Attribute::Reset.to_string(), "");
				let byte = plain.find("opens").or(plain.find("drag")).expect("every row carries its detail");
				plain[..byte].chars().count()
			})
			.collect();
		assert_eq!(at[0], at[1], "{drawn:?}");
		assert_eq!(at[0], at[2], "{drawn:?}");
	}

	#[test]
	fn quitting_the_how_menu_backs_out_the_way_an_empty_line_does() {
		// Two menus deep is two ways to change your mind, and both have to mean
		// the same thing: the first `q` lands on the source menu, the second
		// leaves.
		let mut io = Scripted::new(script([row(Look::Vcds), quit(), quit()]));
		assert_eq!(choose(&mut io, &mut no_dialog(), None).unwrap(), None);
		assert_eq!(menus(&io), 2, "it went back before anybody left: {:?}", io.seen);
		assert!(io.typed.is_empty(), "and nothing was asked for in words: {:?}", io.typed);
	}

	#[test]
	fn the_dialog_answers_the_question_with_no_line_typed_at_all() {
		// The point of the row. The folder the panel hands back is the answer,
		// and the panel is titled with the question it is answering — a window
		// over a terminal has to say which of the two folders it wants.
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(script([row(Look::Odis), vec![how_row(How::Dialog)]]));
		let (mut dialog, titles) = windows(vec![Some(project.clone())]);
		let chosen = choose(&mut io, &mut dialog, None).unwrap();
		assert_eq!(chosen, Some(Choice::only(Source::Odis { dir: project })));
		assert!(io.typed.is_empty(), "nobody was asked to type anything: {:?}", io.typed);
		assert_eq!(*titles.borrow(), ["Where is the ODIS project?"]);
	}

	#[test]
	fn a_dialog_that_hands_nothing_back_lands_on_the_prompt_rather_than_nowhere() {
		// One `None` for two cases — they cancelled, or there is no display and
		// no window could be shown at all. Neither ends the question, because on
		// a machine with no window server the row above is dead and landing
		// silently on nothing would read as a hang.
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(script([row(Look::Odis), vec![how_row(How::Dialog)], again(&project)]));
		let chosen = choose(&mut io, &mut no_dialog(), None).unwrap();
		assert_eq!(chosen, Some(Choice::only(Source::Odis { dir: project })));
		let said = io.all_said();
		assert!(said.contains("No folder came back"), "it says why it is asking in words: {said}");
	}

	#[test]
	fn a_wrong_folder_out_of_the_dialog_is_refused_and_the_panel_comes_back() {
		// The same rule the typed prompt follows: a wrong folder is a thing to
		// correct, not a reason to end the question. Correcting it in a chooser
		// means the chooser again.
		let here = tempfile::tempdir().unwrap();
		let music = here.path().join("music");
		std::fs::create_dir_all(&music).unwrap();
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(script([row(Look::Odis), vec![how_row(How::Dialog)]]));
		let (mut dialog, titles) = windows(vec![Some(music.clone()), Some(project.clone())]);
		let chosen = choose(&mut io, &mut dialog, None).unwrap();
		assert_eq!(chosen, Some(Choice::only(Source::Odis { dir: project })));
		assert_eq!(titles.borrow().len(), 2, "it opened again");
		let said = io.all_said();
		assert!(said.contains(&music.display().to_string()), "the folder is named: {said}");
		assert!(said.contains("AStringData.data.gz"), "and what was expected: {said}");
	}

	#[test]
	fn a_directory_that_is_neither_is_refused_by_name_and_asked_for_again() {
		let here = tempfile::tempdir().unwrap();
		let music = here.path().join("music");
		std::fs::create_dir_all(&music).unwrap();
		let install = vcds(here.path());
		let mut io = Scripted::new(script([row(Look::Vcds), typed(&music), again(&install)]));
		assert_eq!(
			choose(&mut io, &mut no_dialog(), None).unwrap(),
			Some(Choice::only(Source::Vcds { dir: install }))
		);
		let said = io.all_said();
		assert!(said.contains(&music.display().to_string()), "the path is named: {said}");
		assert!(said.contains("Labels/") && said.contains("UDS_EV/"), "what was expected is named: {said}");
		assert_eq!(io.typed.len(), 2, "a refusal asks again rather than ending the command");
	}

	#[test]
	fn pointing_inside_an_installation_names_the_root_one_level_up() {
		// The common miss: a file manager opened `Labels/` to look at it, and
		// that is the path that got pasted.
		let here = tempfile::tempdir().unwrap();
		let install = vcds(here.path());
		let labels = install.join("Labels");
		let mut io = Scripted::new(script([row(Look::Vcds), typed(&labels), again(&install)]));
		choose(&mut io, &mut no_dialog(), None).unwrap();
		let said = io.all_said();
		assert!(said.contains("is inside"), "{said}");
		assert!(said.contains(&install.display().to_string()), "it names the root to use: {said}");
	}

	#[test]
	fn pointing_at_the_folder_above_names_the_one_that_does_look_right() {
		// The other common miss: `~/Downloads` instead of `~/Downloads/SK37X`.
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(script([row(Look::Odis), typed_odis(here.path()), again(&project)]));
		choose(&mut io, &mut no_dialog(), None).unwrap();
		let said = io.all_said();
		assert!(said.contains(&project.display().to_string()), "it names what they probably meant: {said}");
	}

	#[test]
	fn pointing_at_the_other_kind_says_which_kind_it_actually_is() {
		let here = tempfile::tempdir().unwrap();
		let install = vcds(here.path());
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(script([row(Look::Odis), typed_odis(&install), again(&project)]));
		choose(&mut io, &mut no_dialog(), None).unwrap();
		let said = io.all_said();
		assert!(said.contains("is a VCDS installation, not an ODIS project"), "{said}");
	}

	#[test]
	fn a_path_that_is_not_a_directory_says_so_in_the_words_the_docs_use() {
		let here = tempfile::tempdir().unwrap();
		let archive = here.path().join("vcds-en.zip");
		std::fs::write(&archive, b"PK").unwrap();
		let install = vcds(here.path());
		let mut io = Scripted::new(script([row(Look::Vcds), typed(&archive), again(&install)]));
		choose(&mut io, &mut no_dialog(), None).unwrap();
		let said = io.all_said();
		assert!(said.contains("is a file, not a folder"), "{said}");
		assert!(said.contains("unpack"), "an archive is a case, not a mystery: {said}");
	}

	#[test]
	fn a_path_given_on_the_command_line_skips_the_menu_and_is_recognised() {
		// `vagcan setup ~/Downloads/SK37X` should work without the person having
		// to say which of the two kinds it is — the folder itself says.
		let here = tempfile::tempdir().unwrap();
		let install = vcds(here.path());
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(vec![]);
		assert_eq!(
			choose(&mut io, &mut no_dialog(), Some(&install.display().to_string())).unwrap(),
			Some(Choice::only(Source::Vcds { dir: install }))
		);
		assert_eq!(
			choose(&mut io, &mut no_dialog(), Some(&project.display().to_string())).unwrap(),
			Some(Choice::only(Source::Odis { dir: project }))
		);
		assert!(io.seen.is_empty(), "the menu never appeared");
	}

	#[test]
	fn a_given_path_that_is_neither_names_both_shapes_and_where_vcds_comes_from() {
		let mut io = Scripted::new(vec![]);
		let why = choose(&mut io, &mut no_dialog(), Some("/definitely/not/here")).unwrap_err();
		let why = vag_cli_core::report::render(&why, 0, vag_cli_core::report::Colour::Never);
		assert!(why.starts_with("error: /definitely/not/here is not a directory\n\nhelp: "), "{why}");
		assert!(why.contains("Labels/"), "{why}");
		assert!(why.contains("an ODIS project (folder or `.zip`)"), "the other kind is named too: {why}");
		assert!(
			why.ends_with("\nhelp: run `vagcan setup` with no path to pick one, or `vagcan setup --download <PROJECT>`\n"),
			"{why}"
		);
		assert!(why.lines().all(|l| l.chars().count() <= 100), "short lines: {why}");
	}

	#[test]
	fn a_typo_in_a_middle_component_names_the_path_with_the_rest_appended() {
		let here = tempfile::tempdir().unwrap();
		let meant = here.path().join("Downloads").join("SK37X");
		std::fs::create_dir_all(&meant).unwrap();
		let typed = here.path().join("Dowloads").join("SK37X");
		assert_eq!(misspelt(&typed), Some(meant.clone()));
		let mut io = Scripted::new(vec![]);
		let why = choose(&mut io, &mut no_dialog(), Some(&typed.display().to_string())).unwrap_err();
		let why = vag_cli_core::report::render(&why, 0, vag_cli_core::report::Colour::Never);
		assert!(why.contains(&format!("help: did you mean `{}`?", meant.display())), "{why}");
	}

	#[test]
	fn a_typo_with_no_close_sibling_suggests_nothing() {
		let here = tempfile::tempdir().unwrap();
		std::fs::create_dir_all(here.path().join("Music").join("SK37X")).unwrap();
		assert_eq!(misspelt(&here.path().join("Dowloads").join("SK37X")), None);
	}

	#[test]
	fn a_typo_two_siblings_are_equally_close_to_suggests_nothing() {
		let here = tempfile::tempdir().unwrap();
		std::fs::create_dir_all(here.path().join("Downloads").join("SK37X")).unwrap();
		std::fs::create_dir_all(here.path().join("Dowloadsx").join("SK37X")).unwrap();
		assert_eq!(misspelt(&here.path().join("Dowloads").join("SK37X")), None);
	}

	#[test]
	fn a_typo_is_corrected_only_to_a_path_that_exists() {
		let here = tempfile::tempdir().unwrap();
		std::fs::create_dir_all(here.path().join("Downloads")).unwrap();
		assert_eq!(misspelt(&here.path().join("Dowloads").join("SK37X")), None);
	}

	#[test]
	fn a_given_folder_above_a_project_still_says_what_they_probably_meant() {
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(vec![]);
		let why = choose(&mut io, &mut no_dialog(), Some(&here.path().display().to_string())).unwrap_err();
		let why = vag_cli_core::report::render(&why, 0, vag_cli_core::report::Colour::Never);
		assert!(why.contains(&project.display().to_string()), "{why}");
	}

	#[test]
	fn a_pool_of_any_kind_makes_a_project_not_just_the_service_data_one() {
		// This first matched on `.sd.key`, which is only the commonest of the
		// six kinds a real project carries. A project whose pools happen to be
		// `.bv`/`.fg`/`.pr`/`.cp`/`.vi` is still a project, and turning a real
		// one away at the door is the failure this recognition exists to stop.
		let here = tempfile::tempdir().unwrap();
		for kind in ["sd", "bv", "fg", "pr", "cp", "vi"] {
			let project = odis_of_kind(here.path(), &format!("SK37X-{kind}"), kind);
			assert_eq!(identify(&project), Some(Look::Odis), "a `.{kind}` pool is a pool");
		}
	}

	#[test]
	fn a_directory_of_keys_with_no_string_pool_is_not_a_project() {
		// `.key` on its own is loose — an SSH directory, a certificate store.
		// The two halves are only evidence together.
		let here = tempfile::tempdir().unwrap();
		let keys = here.path().join("keys");
		std::fs::create_dir_all(&keys).unwrap();
		std::fs::write(keys.join("id_rsa.key"), b"").unwrap();
		assert_eq!(identify(&keys), None);
	}

	#[test]
	fn half_an_extraction_is_not_a_project() {
		// The string pool without a single object pool: `vag_data_labels::odis` would
		// be sent looking for objects that are not there.
		let here = tempfile::tempdir().unwrap();
		let half = here.path().join("SK37X");
		std::fs::create_dir_all(&half).unwrap();
		std::fs::write(half.join("AStringData.data.gz"), b"").unwrap();
		assert_eq!(identify(&half), None);
	}

	#[test]
	fn an_odis_project_is_named_by_the_folder_odis_itself_named() {
		// Spec §4.1: the directory name is already the identifier VW's own
		// tooling uses. Asking would invite a second name for one project.
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(vec![]);
		let named = project_id(&mut io, true, &Source::Odis { dir: project }, &[]).unwrap();
		assert_eq!(
			named,
			Named {
				id: "SK37X".into(),
				unasked: false
			}
		);
		assert!(io.typed.is_empty(), "nothing was asked");
		assert!(io.said.is_empty(), "nothing was said: {:?}", io.said);
	}

	#[test]
	fn an_odis_project_landing_on_a_name_already_here_is_adding_to_it() {
		// Spec §5: a second source is added, not swapped in. The closing summary
		// says it (`source added`); this is the landing it is told.
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(vec![]);
		let existing = ["SK37X".to_string()];
		let id = project_id(&mut io, true, &Source::Odis { dir: project }, &existing).unwrap().id;
		assert_eq!(id, "SK37X");
		assert_eq!(landing(&id, &existing, &[]), Landing::Adds);
	}

	#[test]
	fn a_source_read_into_this_project_before_is_read_again() {
		// e2e79a7 made a reread replace the source's `sources.json` entry, and the
		// rows it wrote go with it: a reread, not a second source.
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK37X");
		let mut io = Scripted::new(vec![]);
		let existing = ["SK37X".to_string()];
		assert_eq!(project_id(&mut io, true, &Source::Odis { dir: project }, &existing).unwrap().id, "SK37X");
		assert_eq!(landing("SK37X", &existing, &existing), Landing::Rereads);

		let install = vcds(here.path());
		let mut io = Scripted::new(vec![Answer::Type(String::new())]);
		assert_eq!(project_id(&mut io, true, &Source::Vcds { dir: install }, &existing).unwrap().id, "SK37X");
	}

	#[test]
	fn an_odis_folder_whose_name_is_no_folder_name_is_offered_a_cleaned_one() {
		// A project unpacked into "SK 37X (copy)" still has to land somewhere.
		let here = tempfile::tempdir().unwrap();
		let project = odis(here.path(), "SK 37X (copy)");
		let mut io = Scripted::new(vec![Answer::Type(String::new())]);
		let id = project_id(&mut io, true, &Source::Odis { dir: project }, &[]).unwrap().id;
		assert_eq!(io.defaults(), ["SK-37X-copy"], "the offered default is the folder name, cleaned");
		assert_eq!(id, "SK-37X-copy");
		// A default out of nowhere is worse than no default: it has to say
		// where it came from, or nobody can tell it from an invention.
		let said = io.all_said();
		assert!(said.contains("SK 37X (copy)"), "the folder it came from is named: {said}");
		assert!(said.contains("SK-37X-copy"), "{said}");
	}

	#[test]
	fn a_vcds_project_is_asked_for_and_defaults_to_default() {
		// D3: no S42 lookup exists, so there is nothing to derive a name from.
		let here = tempfile::tempdir().unwrap();
		let install = vcds(here.path());
		let mut io = Scripted::new(vec![Answer::Type(String::new())]);
		let named = project_id(&mut io, true, &Source::Vcds { dir: install }, &[]).unwrap();
		assert_eq!(named.id, "default");
		assert!(!named.unasked, "pressing Enter on the question is an answer");
		assert_eq!(io.defaults(), ["default"]);
	}

	#[test]
	fn with_no_terminal_the_default_is_taken_and_nothing_introduces_a_question() {
		// The stray line: `Projects already here: SK37X` printed above a question
		// that never came. Without a terminal nothing is said and nothing asked; the
		// caller's `project` line says the default was taken.
		let here = tempfile::tempdir().unwrap();
		let install = vcds(here.path());
		let mut io = Scripted::new(vec![]);
		let named = project_id(&mut io, false, &Source::Vcds { dir: install }, &["SK37X".to_string()]).unwrap();
		assert_eq!(
			named,
			Named {
				id: "SK37X".into(),
				unasked: true
			}
		);
		assert!(io.said.is_empty(), "{:?}", io.said);
		assert!(io.typed.is_empty(), "nothing was asked");
		// The same for a folder that needs cleaning: its line belongs with the question.
		let project = odis(here.path(), "SK 37X (copy)");
		let mut io = Scripted::new(vec![]);
		let named = project_id(&mut io, false, &Source::Odis { dir: project }, &[]).unwrap();
		assert_eq!((named.id.as_str(), named.unasked), ("SK-37X-copy", true));
		assert!(io.said.is_empty(), "{:?}", io.said);
	}

	#[test]
	fn with_one_project_already_here_that_is_what_pressing_enter_takes() {
		// Better than `default`: a second VCDS build on the same laptop is
		// almost always the same car, and `default` beside `SK37X` would split
		// one platform's data across two projects for the price of one keystroke.
		let here = tempfile::tempdir().unwrap();
		let install = vcds(here.path());
		let mut io = Scripted::new(vec![Answer::Type(String::new())]);
		let id = project_id(&mut io, true, &Source::Vcds { dir: install }, &["SK37X".to_string()])
			.unwrap()
			.id;
		assert_eq!(id, "SK37X");
	}

	#[test]
	fn with_several_projects_here_they_are_all_named_so_one_can_be_typed() {
		let here = tempfile::tempdir().unwrap();
		let install = vcds(here.path());
		let mut io = Scripted::new(vec![Answer::Type("SK37X".to_string())]);
		let existing = ["SK37X".to_string(), "default".to_string()];
		assert_eq!(project_id(&mut io, true, &Source::Vcds { dir: install }, &existing).unwrap().id, "SK37X");
		let said = io.all_said();
		assert!(said.contains("SK37X") && said.contains("default"), "both are on screen: {said}");
		assert_eq!(io.defaults(), ["default"], "with more than one there is nothing to guess");
	}

	#[test]
	fn the_refusal_points_at_the_directory_projects_are_actually_in() {
		// A literal path in printed copy is a promise, and this one has already
		// moved once (`projects/` → `data/`). It is resolved from the module
		// that owns the layout rather than spelled out here, so the next move
		// cannot leave a person looking for a directory nobody has.
		let here = tempfile::tempdir().unwrap();
		let install = vcds(here.path());
		let mut io = Scripted::new(vec![Answer::Type("no/pe".to_string()), Answer::Type("ok".to_string())]);
		project_id(&mut io, true, &Source::Vcds { dir: install }, &[]).unwrap();
		let said = io.all_said();
		assert!(!said.contains(".vagcan/projects"), "the directory that no longer exists: {said}");
		let real = crate::datadir::projects_dir().unwrap();
		assert!(
			said.contains(&real.display().to_string()),
			"it names where a project really lands: {said}"
		);
	}

	#[test]
	fn a_name_that_could_not_be_a_folder_is_refused_and_asked_again() {
		let here = tempfile::tempdir().unwrap();
		let install = vcds(here.path());
		let mut io = Scripted::new(vec![Answer::Type("my car/2".to_string()), Answer::Type("my-car-2".to_string())]);
		let id = project_id(&mut io, true, &Source::Vcds { dir: install }, &[]).unwrap().id;
		assert_eq!(id, "my-car-2");
		let said = io.all_said();
		assert!(said.contains("my car/2"), "{said}");
		assert!(said.contains('/'), "the character that would put it elsewhere is named: {said}");
		assert_eq!(io.typed.len(), 2, "it asked again rather than giving up");
	}

	#[test]
	fn a_name_that_would_climb_out_of_the_projects_folder_is_refused() {
		let here = tempfile::tempdir().unwrap();
		let install = vcds(here.path());
		let mut io = Scripted::new(vec![Answer::Type("..".to_string()), Answer::Type("ok".to_string())]);
		assert_eq!(project_id(&mut io, true, &Source::Vcds { dir: install }, &[]).unwrap().id, "ok");
		assert!(io.all_said().contains(".."), "{:?}", io.said);
	}

	#[test]
	fn a_pasted_path_survives_the_way_a_terminal_hands_one_over() {
		// A folder dropped on a terminal arrives backslash-escaped; one pasted
		// out of a file manager arrives quoted; one typed by a person arrives
		// with a `~` that no process expands for itself.
		assert_eq!(expand("'/Users/you/My Downloads/SK37X'"), Path::new("/Users/you/My Downloads/SK37X"));
		assert_eq!(expand("\"/Users/you/SK37X\""), Path::new("/Users/you/SK37X"));
		assert_eq!(expand("/Users/you/My\\ Downloads/SK37X"), Path::new("/Users/you/My Downloads/SK37X"));
		assert_eq!(expand("  /Users/you/SK37X  "), Path::new("/Users/you/SK37X"));
		let home = dirs::home_dir().unwrap();
		assert_eq!(expand("~/Downloads/SK37X"), home.join("Downloads/SK37X"));
		assert_eq!(expand("~"), home);
		// Not a home directory of somebody else's — this tool does not know
		// where that is, and guessing would land on a path nobody meant.
		assert_eq!(expand("~someone/else"), Path::new("~someone/else"));
	}

	/// Build a minimal stored-only ZIP archive for tests without external tools.
	fn write_stored_zip(path: &Path, entries: &[(&str, &[u8])]) {
		fn crc32(bytes: &[u8]) -> u32 {
			let mut crc = 0xFFFF_FFFFu32;
			for &b in bytes {
				crc ^= u32::from(b);
				for _ in 0..8 {
					crc = (crc >> 1) ^ (0xEDB8_8320 & (crc & 1).wrapping_neg());
				}
			}
			!crc
		}
		let mut out = Vec::new();
		let mut cd = Vec::new();
		for &(name, body) in entries {
			let off = out.len() as u32;
			let crc = crc32(body);
			let len = body.len() as u32;
			let nlen = name.len() as u16;
			out.extend_from_slice(&0x0403_4b50u32.to_le_bytes());
			out.extend_from_slice(&[20, 0, 0, 0, 0, 0, 0, 0, 0, 0]);
			out.extend_from_slice(&crc.to_le_bytes());
			out.extend_from_slice(&len.to_le_bytes());
			out.extend_from_slice(&len.to_le_bytes());
			out.extend_from_slice(&nlen.to_le_bytes());
			out.extend_from_slice(&0u16.to_le_bytes());
			out.extend_from_slice(name.as_bytes());
			out.extend_from_slice(body);

			cd.extend_from_slice(&0x0201_4b50u32.to_le_bytes());
			cd.extend_from_slice(&[20, 0, 20, 0, 0, 0, 0, 0, 0, 0, 0, 0]);
			cd.extend_from_slice(&crc.to_le_bytes());
			cd.extend_from_slice(&len.to_le_bytes());
			cd.extend_from_slice(&len.to_le_bytes());
			cd.extend_from_slice(&nlen.to_le_bytes());
			cd.extend_from_slice(&[0; 12]);
			cd.extend_from_slice(&off.to_le_bytes());
			cd.extend_from_slice(name.as_bytes());
		}
		let cd_off = out.len() as u32;
		let cd_len = cd.len() as u32;
		let count = entries.len() as u16;
		out.extend_from_slice(&cd);
		out.extend_from_slice(&0x0605_4b50u32.to_le_bytes());
		out.extend_from_slice(&[0; 4]);
		out.extend_from_slice(&count.to_le_bytes());
		out.extend_from_slice(&count.to_le_bytes());
		out.extend_from_slice(&cd_len.to_le_bytes());
		out.extend_from_slice(&cd_off.to_le_bytes());
		out.extend_from_slice(&0u16.to_le_bytes());
		std::fs::write(path, out).unwrap();
	}

	#[test]
	fn an_odis_zip_archive_is_recognised_and_named_by_its_stem() {
		let here = tempfile::tempdir().unwrap();
		let zip = here.path().join("SK37X.zip");
		write_stored_zip(&zip, &[("SK37X/AStringData.data.gz", b""), ("SK37X/0.0.0@BL_BCM.sd.key", b"")]);
		assert_eq!(identify(&zip), Some(Look::Odis));

		let mut io = Scripted::new(vec![]);
		let chosen = choose(&mut io, &mut no_dialog(), Some(&zip.display().to_string())).unwrap();
		assert_eq!(chosen, Some(Choice::only(Source::Odis { dir: zip.clone() })));

		let named = project_id(&mut io, true, &Source::Odis { dir: zip }, &[]).unwrap();
		assert_eq!(named.id, "SK37X");
	}

	#[test]
	fn downloading_odis_picks_a_hosted_project_from_the_submenu() {
		let at = MENU
			.iter()
			.position(|(_, _, pick)| *pick == Pick::DownloadOdis)
			.expect("Download ODIS row");
		let mut io = Scripted::new(vec![Answer::Pick(at), Answer::Pick(0)]);
		let chosen = choose(&mut io, &mut no_dialog(), None).unwrap();
		assert_eq!(
			chosen,
			Some(Choice::only(Source::DownloadOdis {
				id: super::super::vendor::HOSTED_ODIS[0].0.to_string(),
			}))
		);
	}

	#[test]
	fn odis_plus_vcds_can_download_both_sources_without_local_folders() {
		let dl_odis = ODIS_PAIR_HOW_MENU
			.iter()
			.position(|(_, _, h)| *h == How::DownloadOdis)
			.expect("Download ODIS option inside pair");
		let mut io = Scripted::new(script([
			pair_row(),
			vec![Answer::Pick(dl_odis), Answer::Pick(1)],
			wording_row(Wording::Download),
		]));
		let chosen = choose(&mut io, &mut no_dialog(), None).unwrap().unwrap();
		assert_eq!(
			chosen.source,
			Source::DownloadOdis {
				id: super::super::vendor::HOSTED_ODIS[1].0.to_string(),
			}
		);
		assert_eq!(chosen.names, Some(Source::DownloadVcds));
	}

	#[test]
	fn odis_zip_dialog_calls_file_picker_and_accepts_odis_archive() {
		struct FileDialog(Option<PathBuf>);
		impl Dialog for FileDialog {
			fn folder(&mut self, _: &str) -> Option<PathBuf> {
				panic!("expected file picker, not folder picker")
			}
			fn file(&mut self, _: &str) -> Option<PathBuf> {
				self.0.take()
			}
		}
		let here = tempfile::tempdir().unwrap();
		let zip = here.path().join("SK37X.zip");
		write_stored_zip(&zip, &[("SK37X/AStringData.data.gz", b""), ("SK37X/0.0.0@BL_BCM.sd.key", b"")]);
		let mut io = Scripted::new(script([row(Look::Odis), vec![how_row_for(Look::Odis, How::ZipDialog)]]));
		let mut dialog = FileDialog(Some(zip.clone()));
		let chosen = choose(&mut io, &mut dialog, None).unwrap();
		assert_eq!(chosen, Some(Choice::only(Source::Odis { dir: zip })));
	}
}
