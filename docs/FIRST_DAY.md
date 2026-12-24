# First day with Métrologie

For someone who has a phone, a digital caliper and an object they want a case for. It describes the app on `main` as of 2026-12-22, written from the screens' code. **The guide as a whole has not been walked through on a device.** What has and has not run is in [STATUS.md](STATUS.md); what the app does and does not claim is in [CLAIMS.md](CLAIMS.md); calipers are in [INSTRUMENT_SUPPORT.md](INSTRUMENT_SUPPORT.md). Bold words are labels on screen.

Before you start: **nothing made by this app has been printed.** Uncertainties are placeholders and the fit constants of the case are assumed. Treat the first print as a test piece.

## 1. Install

Download the APK from [Releases](https://github.com/ventouxlabs/metrologie-caliper/releases) and open it, or add `https://github.com/ventouxlabs/metrologie-caliper` to Obtainium. While that page is empty, build from source (see the [README](../README.md#build)) and install the `foss` debug APK with `adb`. The phone needs Android 12 or later. A debug build shows a demo bar at the top (**Demo mode (debug build)**, with **Start demo project** and **Simulate next reading**): it makes simulated readings, and a project that uses them is marked synthetic. You do not need it.

## 2. The three tabs

| Tab | What is there |
|---|---|
| **Home** | The caliper status pill (**No caliper connected. Tap to pair**), **Make a phone case** with its **Start** button, **Photograph something**, **Continue** (unfinished work) and **Recent** |
| **Library** | The list of projects. The menu at the top has **Phone case**, **Photograph something**, **Other part** and **Import package** |
| **Settings** | The tools: **Measure**, **Devices**, **Camera**, **Export** |

On a wide screen (unfolded foldable, tablet) the tabs are a rail at the side.

## 3. Your caliper

You can do everything by typing the number from the caliper's display. To start, do that.

You can connect a caliper before there is any project: in the phone-case steps, behind the Home pill, or from **Settings** > **Devices**. The connection carries over into the project you then create or open, and closing a project disconnects. A reading that arrives while no project is open is not saved; a short message says so.

A caliper that types like a keyboard must first be paired in the Android Bluetooth settings. **Devices** then lists it under its keyboard name; connect that entry. Only its keys are recorded. After the caliper has been off, connect it again; until then the app ignores the numbers it types and asks whether it is your caliper. **Connect caliper** in that question connects it too. See [INSTRUMENT_SUPPORT.md](INSTRUMENT_SUPPORT.md) for what has been tried.

The app asks for the Bluetooth permission (**Allow Bluetooth**) only on the caliper screens. It asks for no location permission.

## 4. A phone case

Press **Start** on **Home**. There are five short steps and **Back** on each after the first. **Cancel** throws the entries away; the phone's Back keeps them, and **Continue** on Home brings them back.

1. **Which phone?** A name for the file; it can stay empty. **Ask my Claude or ChatGPT app (photo)** hands a photo, which you see first, to a chat app you choose; **Paste the answer** fills the fields. The app itself sends nothing. The `arcore` build also has **Fill from a photo (online, my key)**; no live call with it has ever been made.
2. **Do you know its size?** Optional rough length, width and thickness in millimetres: fill all three or none (**Skip**). They are a guess that your readings replace.
3. **Connect your caliper** Press **Connect**, or pick **I'll type the numbers** on a first run. This step is left out if a caliper is already connected.
4. **Cut-outs** Optional, and only if you typed length and width. **Take photo** of the back of the phone, tap its four corners, then pick **Camera**, **Button**, **Port**, **Speaker** or **Bump-out** and drag a box. A **Bump-out** is for a plug that stays attached: you type how far it stands out. Sizes from the photo are estimates. **Skip** leaves this out.
5. **Ready to measure** Press **Start measuring**.

## 5. Measuring

The screen asks for one size at a time under **Measure this**: length, width, thickness, then optional second looks (**Optional: check another spot**, with **Skip this check**).

1. Zero the caliper, keep the jaws square to the object and close them with light force.
2. Type the number under **Type a reading** and press **Enter**. With a connected caliper you can press its data button instead.
3. If a **Confirm reading** card appears, check the number and press **Confirm**. **Correct** changes it and **Retake** drops it. A first reading of a size with nothing to compare it with waits for this.

**Undo** takes back the last step. **Show details** says why this size is asked and which jaws it needs. To connect a caliper now: press **Back** (you are on the Library), open **Settings** > **Devices**, press **Connect** on the caliper's card, then **Settings** > **Measure**. The caliper cannot say which jaws you use; tell the app with the jaw choice on the card.

When the needed sizes are in, press **See your case**. "Determined" means the readings fix every size. It does not mean anything has been checked.

## 6. Your case

The **Your phone case** screen shows a coarse 3D preview (drag to turn) and:

| Control | What it does |
|---|---|
| **Share STL** | Hands the case mesh to another app, such as a slicer or a file manager. The shared copy has `_PLACEHOLDER` in its name |
| **More** > **Share OpenSCAD** | The case as an editable OpenSCAD script |
| **More** > **Share 3MF** | The same shape as the STL. Not checked in Snapmaker Orca; if it does not open, use the STL |
| **More** > **Go to full bundle (Export tab)** | Every file of the export |
| **Why** | What the case rests on |

Before printing, open the file in your slicer and look at it. After printing, hold it against the phone; do not assume it fits.

## 7. Something that is not a phone

**Photograph something** builds a case (a shell with a floor and a rim) around an outline you tap on a photo. It suits box-shaped objects; other outlines are experimental.

1. **Take a photo** or **Pick a photo**, from straight above. The photo is not kept.
2. Tap each corner, going round once (**Outline points**). Use **Opening in the back**, **Opening in the side** or **Something sticks out** to drag a box over a feature. **Undo**, **Delete point** and **Remove all** edit. Then press **Next**.
3. **Finish with the caliper**: two sides and the height, plus how far each thing sticks out. On each line type the number and press **Use this number**, or **Use the caliper value**, then **Yes, use it**. Then press **Next**.
4. **Make the case**. It opens the result screen, titled **Your case**.

For a measured model of a part, use **Other part** in the Library menu and choose a template. Files can be written for every template: a rectangular plate with 1 to 6 holes along each side, a plate with a slot, a rectangular block, an L-bracket, a cylinder (plain, hollow or with a blind bore) and a stepped shaft. An export is refused, with the reason, when the readings make no such part: no wall, floor or shoulder, holes that overlap, a hole or slot that reaches an edge, or a bracket leg that is not longer than the other leg is thick. The ends of a slot are assumed to be half circles and the legs of a bracket square to each other.

In the files of a plate the holes are where your readings put them. A rectangular block also gets the case files listed below.

## 8. Files and formats

**Settings** > **Export** shows whether an export can run, lets you choose **Scripts (OpenSCAD, CadQuery, build123d)**, **SVG and DXF drawings**, **STL and 3MF meshes** and **JSON and CSV readings**, and has the **Export** button. **Refuse to export while uncertainty is placeholder** refuses every export today, because every uncertainty is a placeholder.

| File in a bundle | What it is |
|---|---|
| `<stem>.scad`, `<stem>_cadquery.py`, `<stem>_build123d.py` | The part as scripts with named sizes. The app does not run them |
| `<stem>.svg`, `<stem>.dxf` | Flat drawings |
| `<stem>.stl`, `<stem>.3mf` | Mesh of the plain part |
| `<stem>_phone_case.scad`, `.stl`, `.3mf` | The case (block projects) |
| `<stem>_outline_case.scad`, `.stl`, `.3mf` | The case around a tapped outline that is not a box; the plain-part files are then left out |
| `readings.json`, `readings.csv` | Every reading with how it was taken, also those you took again (`current` is false for them) |
| `export.json` | What the bundle contains and what it rests on |

The share buttons hand out a copy in which the serial number of the caliper is replaced; the file in the project keeps it.

To move a whole project, use the menu of the open project in the Library: **Share package** writes a `.metrologie` file. **Full (private archive)** keeps photos with their EXIF data, instrument serial numbers, Bluetooth addresses and inspector logs, so keep it to yourself. **Share** removes those, and the exported files too (they name the instrument; the receiver can export again). **Import package** reads one back.

## Open questions / unverified

- The guide has not been followed on a phone from a fresh install, and nobody other than its author has read it against the screens.
- Connecting a caliper from inside the app (keyboard type or Sylvac) is not recorded as done on a device.
- No case has been printed.
