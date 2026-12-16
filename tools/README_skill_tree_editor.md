# Forgified skill tree editor

This is a standalone Python desktop editor for the same `skill_tree_editor.json`
draft used by Forgified's in-game editor. It uses Tkinter from Python's
standard library and reads the node frame and edge textures directly from
`src/main/resources/Common/UI/Custom/Pages`.

## Launch

From the repository root:

```powershell
python tools/skill_tree_editor.py
```

On Windows, double-click `tools/Run_Skill_Tree_Editor.bat` for one-click launch.

## Standalone Windows application

To build a single-file executable, run `tools/Build_Forgified_Editor.bat`.
The build computer needs Python 3 with Tkinter; the script installs PyInstaller
if it is missing. The finished `tools/dist/ForgifiedSkillTreeEditor.exe` bundles
Python, Tkinter, the editor artwork, and a starter tree, so players using the EXE
do not need to install Python or Tkinter.

On first launch, the EXE copies its starter tree to
`%LOCALAPPDATA%/ForgifiedSkillTreeEditor/skill_tree_editor.json`. Use **Open**
to edit another JSON file. To display game item icons, select the game's
`Assets.zip` with **Load game icons**.

Pass a different tree file as an argument to edit it instead:

```powershell
python tools/skill_tree_editor.py path\to\skill_tree_editor.json
```

The default file is `server/Server/character_path/skill_tree_editor.json`.
Use **Save As** to keep an alternate draft separate.

To display native item icons inside nodes, click **Load game icons** and
select the game's asset archive. The editor still works without it; nodes use
their item IDs in the inspector and display the same in-game node frames.

## Editing controls

- Click a node to inspect it. Drag to move it; Ctrl-click adds/removes nodes from
  the selection. Drag empty canvas to box-select a group; Shift-drag adds to the
  current selection.
- Use the **Tree Navigator** to filter nodes by name, ID, type, or category.
  Enter cycles through matches; click a result to center and select it. The
  category checkboxes filter both the canvas and overview map.
- Use **+ Node**, then click the canvas to place it. Placement respects Snap.
  **Link** connects the two selected nodes directly, or enters link mode so you
  can click two nodes in sequence.
- Select at least two nodes to use **Align Row**, **Align Column**, **Space X**,
  **Space Y**, **Flip H**, or **Flip V**. The spacing tools need at least three
  nodes. Flips mirror the selection around its bounding-box center. **Focus**
  frames the selected nodes, while **Fit** frames all currently visible groups.
- The inspector edits the node name, icon IDs/texture, type, category, rank,
  coordinates, bonuses, and connected links. Properties apply when you leave a
  field; dropdown choices apply immediately. The Apply Properties button remains
  available for explicit commits. With multiple nodes selected, the name field
  stays editable and applies one shared name to every selected node.
- Mouse wheel zooms around the cursor. Middle/right drag, hold Space and drag,
  or activate **Pan** to move around. The overview map jumps to a location.
- Ctrl+F focuses navigator search. Ctrl+S saves, Ctrl+O opens, Ctrl+Z/Y undo/redo,
  Ctrl+D duplicates, and Delete removes the selected nodes and their links.

The editor keeps unknown JSON properties when it reads and writes the draft.

To add procedural branches for any missing weapon classes to the bundled tree,
run `python tools/generate_weapon_class_branches.py`. It updates the resource,
local server asset, and local server runtime draft without replacing existing
class branches.
It does not change the in-game editor or build configuration.
