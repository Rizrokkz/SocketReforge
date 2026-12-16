#!/usr/bin/env python3
"""Standalone desktop editor for Forgified skill trees.

Uses Tkinter from Python's standard library and the node frame PNGs shipped in
src/main/resources/Common/UI/Custom/Pages. Pillow is not required. To display
native item icons, use Load game icons and select the game's
Assets.zip file.
"""

from __future__ import annotations

import base64
import copy
import json
import math
import os
import re
import sys
import time
import tkinter as tk
import zipfile
from fractions import Fraction
from pathlib import Path
from tkinter import filedialog, messagebox, simpledialog, ttk


FROZEN = bool(getattr(sys, "frozen", False))
if FROZEN:
    ROOT = Path(getattr(sys, "_MEIPASS")) / "ForgifiedEditorData"
    CUSTOM_UI = ROOT / "Common" / "UI" / "Custom"
    _user_data = Path(os.environ.get("LOCALAPPDATA", Path.home() / "AppData" / "Local"))
    DEFAULT_TREE = _user_data / "ForgifiedSkillTreeEditor" / "skill_tree_editor.json"
    _bundled_tree = ROOT / "skill_tree_editor.json"
    if not DEFAULT_TREE.exists():
        try:
            DEFAULT_TREE.parent.mkdir(parents=True, exist_ok=True)
            DEFAULT_TREE.write_bytes(_bundled_tree.read_bytes())
        except OSError:
            # Keep the editor usable if the profile folder is read-only; users can Save As.
            DEFAULT_TREE = _bundled_tree
else:
    ROOT = Path(__file__).resolve().parents[1]
    DEFAULT_TREE = ROOT / "server" / "Server" / "character_path" / "skill_tree_editor.json"
    CUSTOM_UI = ROOT / "src" / "main" / "resources" / "Common" / "UI" / "Custom"
PAGE_ASSETS = CUSTOM_UI / "Pages"

NODE_TYPES = {
    "SMALL": (30, 4, "Small"),
    "MEDIUM": (42, 3, "Medium"),
    "KEYSTONE": (58, 1, "KeyStone"),
    "START": (66, 1, "KeyStone"),
    "PATH": (20, 1, "Path"),
}
CATEGORIES = [
    "VITALITY", "ARCANA", "ENDURANCE", "COMBAT", "GUARD", "DAGGERS",
    "SWORDS", "AXES", "MACES", "SPEARS", "SHORTBOWS", "CROSSBOWS", "STAFFS",
]
BONUSES = [
    "MAX_HEALTH_FLAT", "HEALTH_REGEN_PER_SECOND", "MAX_MANA_FLAT", "MANA_REGEN_PER_SECOND",
    "MAX_STAMINA_FLAT", "STAMINA_REGEN_PER_SECOND", "REFINING_CHANCE", "REFINING_BREAK_PROTECTION",
    "REFINING_DEGRADE_PROTECTION", "REFINING_SAME_CHANCE", "REFINING_UPGRADE_CHANCE",
    "REFINING_JACKPOT_CHANCE", "SOCKET_CHANCE", "DAMAGE_PERCENT", "DAMAGE_RESISTANCE",
    "CRIT_CHANCE_PERCENT", "CRIT_DAMAGE_PERCENT", "ATTACK_SPEED_PERCENT", "LORE_XP_GAIN_PERCENT",
    "ELEMENTAL_DAMAGE", "ELEMENTAL_DOT_CRIT_CHANCE", "ELEMENTAL_DOT_CRIT_DAMAGE",
    "ELEMENTAL_STACK_BASE", "POISON_STACK_BASE", "BLEED_STACK_BASE",
]
CATEGORY_COLORS = {
    "VITALITY": "#5aad79", "ARCANA": "#668fd1", "ENDURANCE": "#d5a544",
    "COMBAT": "#d56858", "GUARD": "#55aeb0", "DAGGERS": "#c76bd6",
    "SWORDS": "#6aa9e9", "AXES": "#da7452", "MACES": "#dcaa54",
    "SPEARS": "#72bf82", "SHORTBOWS": "#54b9b6", "CROSSBOWS": "#a2b951",
    "STAFFS": "#9a83e8",
}
BG = "#080c12"
PANEL = "#111923"
PANEL_ALT = "#192331"
TEXT = "#d8e1ec"
MUTED = "#8795a5"
ACCENT = "#f4d35e"
EDGE = "#394555"

# Level-of-detail knobs (screen pixels / zoom). Lower = prettier, higher = faster.
LOD_DOT_PX = 12               # nodes drawn smaller than this become plain dots
EDGE_TEXTURE_MIN_SCALE = 0.6  # below this zoom, edges are plain lines
EDGE_TEXTURE_MAX_EDGES = 250  # ...and so are they when more edges than this are on screen


def node_size(node: dict) -> int:
    return NODE_TYPES.get(str(node.get("type", "SMALL")).upper(), NODE_TYPES["SMALL"])[0]


def center(node: dict) -> tuple[float, float]:
    size = node_size(node)
    return float(node.get("x", 0)) + size / 2, float(node.get("y", 0)) + size / 2


def edge_key(first: str, second: str) -> frozenset[str]:
    return frozenset((first, second))


class ScrollFrame(ttk.Frame):
    """Small scrollable properties panel using only Tk."""

    def __init__(self, parent: tk.Misc):
        super().__init__(parent)
        self.canvas = tk.Canvas(self, bg=PANEL, highlightthickness=0, width=335)
        self.scrollbar = ttk.Scrollbar(self, orient="vertical", command=self.canvas.yview)
        self.body = ttk.Frame(self.canvas, style="Panel.TFrame")
        self.window = self.canvas.create_window((0, 0), window=self.body, anchor="nw")
        self.canvas.configure(yscrollcommand=self.scrollbar.set)
        self.canvas.pack(side="left", fill="both", expand=True)
        self.scrollbar.pack(side="right", fill="y")
        self.body.bind("<Configure>", lambda _e: self.canvas.configure(scrollregion=self.canvas.bbox("all")))
        self.canvas.bind("<Configure>", lambda e: self.canvas.itemconfigure(self.window, width=e.width))


class SkillTreeEditor:
    def __init__(self, root: tk.Tk, path: Path | None = None):
        self.root = root
        self.path = path or DEFAULT_TREE
        self.doc: dict = {}
        self.selected: set[str] = set()
        self.primary: str | None = None
        self.connect_mode = False
        self.connect_first: str | None = None
        self.place_mode = False
        self.space_held = False
        self.snap_enabled = tk.BooleanVar(value=True)
        self.grid_enabled = tk.BooleanVar(value=True)
        self.labels_enabled = tk.BooleanVar(value=False)
        self.navigator_query_var = tk.StringVar()
        self.category_visible = {category: tk.BooleanVar(value=True) for category in CATEGORIES}
        self.pan_mode = tk.BooleanVar(value=False)
        self.scale = 1.0
        self.pan_x = 0.0
        self.pan_y = 0.0
        self.drag_state: dict | None = None
        self.undo_stack: list[str] = []
        self.redo_stack: list[str] = []
        self.dirty = False
        self.asset_zip: zipfile.ZipFile | None = None
        self.zip_icon_entries: dict[str, str] = {}
        self.photo_cache: dict[object, tk.PhotoImage] = {}
        self.file_photo_cache: dict[str, tk.PhotoImage] = {}
        self.active_photos: list[tk.PhotoImage] = []
        self._inspector_widgets: list[tk.Widget] = []
        self._loading_fields = False
        self._multi_name_pending = False
        self.revision = 0                      # bumped on every document change
        self._index: dict[str, dict] = {}
        self._index_src: list | None = None
        self._index_len = -1
        self._draw_job: str | None = None
        self._last_hover = 0.0
        self._minimap_sig: tuple | None = None
        self._missing_files: set[str] = set()
        self._texture_paths: dict[str, Path | None] = {}
        self._navigator_revision = -1
        self._navigator_syncing = False
        self._navigator_job: str | None = None
        self._build_style()
        self._build_modern_ui()
        self.open_tree(self.path, initial=True)
        self._bind_keys()

    def _build_style(self) -> None:
        self.root.title("Forgified — Skill Tree Editor")
        self.root.geometry("1460x900")
        self.root.minsize(950, 620)
        self.root.configure(bg=BG)
        style = ttk.Style(self.root)
        try:
            style.theme_use("clam")
        except tk.TclError:
            pass
        style.configure("TFrame", background=BG)
        style.configure("Panel.TFrame", background=PANEL)
        style.configure("Header.TFrame", background="#0d141e")
        style.configure("Toolbar.TFrame", background="#131d29")
        style.configure("TLabel", background=BG, foreground=TEXT, font=("Segoe UI", 9))
        style.configure("Panel.TLabel", background=PANEL, foreground=TEXT, font=("Segoe UI", 9))
        style.configure("Header.TLabel", background="#0d141e", foreground=TEXT, font=("Segoe UI", 9))
        style.configure("Brand.TLabel", background="#0d141e", foreground=ACCENT,
                        font=("Segoe UI", 14, "bold"))
        style.configure("Muted.TLabel", background=PANEL, foreground=MUTED, font=("Segoe UI", 8))
        style.configure("Title.TLabel", background=PANEL, foreground=ACCENT,
                        font=("Segoe UI", 12, "bold"))
        style.configure("TButton", padding=(8, 5), background=PANEL_ALT, foreground=TEXT)
        style.map("TButton", background=[("active", "#28374a")])
        style.configure("Tool.TButton", padding=(10, 6), background="#202c3a", foreground=TEXT,
                        font=("Segoe UI", 9, "bold"))
        style.map("Tool.TButton", background=[("pressed", "#315578"), ("active", "#2b3c50")])
        style.configure("Accent.TButton", padding=(10, 6), background="#315578", foreground="#ffffff",
                        font=("Segoe UI", 9, "bold"))
        style.map("Accent.TButton", background=[("active", "#3d6b96")])
        style.configure("TEntry", fieldbackground="#0c121b", foreground=TEXT, insertcolor=TEXT)
        style.configure("TCombobox", fieldbackground="#0c121b", foreground=TEXT)
        style.configure("Treeview", background="#0c121b", fieldbackground="#0c121b",
                        foreground=TEXT, rowheight=27, borderwidth=0, font=("Segoe UI", 9))
        style.configure("Treeview.Heading", background=PANEL_ALT, foreground=TEXT, relief="flat")
        style.map("Treeview", background=[("selected", "#315578")])

    def _build_modern_ui(self) -> None:
        header = ttk.Frame(self.root, style="Header.TFrame", padding=(12, 9))
        header.pack(side="top", fill="x")
        ttk.Label(header, text="SOCKET REFORGE", style="Brand.TLabel").pack(side="left")
        ttk.Label(header, text="SKILL TREE STUDIO", style="Header.TLabel",
                  font=("Segoe UI", 9, "bold")).pack(side="left", padx=(12, 14))
        self.file_label = ttk.Label(header, text="", style="Header.TLabel")
        self.file_label.pack(side="left", fill="x", expand=True)
        self.dirty_label = ttk.Label(header, text="SAVED", style="Header.TLabel",
                                     foreground="#72c995", font=("Segoe UI", 8, "bold"))
        self.dirty_label.pack(side="left", padx=8)
        ttk.Button(header, text="Open", command=self.choose_open).pack(side="left", padx=2)
        ttk.Button(header, text="Save", command=self.save, style="Accent.TButton").pack(side="left", padx=2)
        ttk.Button(header, text="Save As", command=self.save_as).pack(side="left", padx=(2, 8))
        ttk.Button(header, text="Undo", command=self.undo).pack(side="left", padx=2)
        ttk.Button(header, text="Redo", command=self.redo).pack(side="left", padx=2)

        self.toolbar = ttk.Frame(self.root, style="Toolbar.TFrame", padding=(9, 7))
        self.toolbar.pack(side="top", fill="x", padx=8, pady=(6, 7))
        tool_row = ttk.Frame(self.toolbar, style="Toolbar.TFrame")
        tool_row.pack(fill="x")
        view_row = ttk.Frame(self.toolbar, style="Toolbar.TFrame")
        view_row.pack(fill="x", pady=(5, 0))
        ttk.Label(tool_row, text="TOOLS", background="#131d29", foreground=MUTED,
                  font=("Segoe UI", 8, "bold")).pack(side="left", padx=(2, 8))
        self.pan_button = ttk.Checkbutton(tool_row, text="Pan", variable=self.pan_mode,
                                          command=self.update_tool_state)
        self.pan_button.pack(side="left", padx=2)
        self.place_button = self._button(tool_row, "+ Node", self.toggle_place_mode)
        self.place_button.configure(style="Tool.TButton")
        self.place_button.pack(side="left", padx=2)
        self.connect_button = self._button(tool_row, "Link", self.toggle_connect_for_selected)
        self.connect_button.configure(style="Tool.TButton")
        self.connect_button.pack(side="left", padx=2)
        ttk.Separator(tool_row, orient="vertical").pack(side="left", fill="y", padx=8)
        self._button(tool_row, "Duplicate", self.duplicate_selection).pack(side="left", padx=2)
        self._button(tool_row, "Delete", self.delete_selection).pack(side="left", padx=2)
        ttk.Label(tool_row, text="ARRANGE", background="#131d29", foreground=MUTED,
                  font=("Segoe UI", 8, "bold")).pack(side="left", padx=(15, 5))
        self.arrange_buttons = []
        for label, callback in (("Align Row", self.align_horizontal), ("Align Column", self.align_vertical),
                                ("Space X", self.distribute_horizontal), ("Space Y", self.distribute_vertical),
                                ("Flip H", self.flip_horizontal), ("Flip V", self.flip_vertical)):
            button = ttk.Button(tool_row, text=label, command=callback)
            button.pack(side="left", padx=2)
            self.arrange_buttons.append(button)
        self._button(view_row, "-", lambda: self.zoom_at(0.85)).pack(side="left", padx=2)
        self._button(view_row, "+", lambda: self.zoom_at(1.18)).pack(side="left", padx=2)
        self._button(view_row, "Fit", self.fit_tree).pack(side="left", padx=2)
        self._button(view_row, "Focus", self.focus_selection).pack(side="left", padx=2)
        self.zoom_label = ttk.Label(view_row, text="100%", background="#131d29", foreground=TEXT,
                                    font=("Segoe UI", 9, "bold"))
        self.zoom_label.pack(side="left", padx=(5, 8))
        ttk.Separator(view_row, orient="vertical").pack(side="left", fill="y", padx=7)
        ttk.Checkbutton(view_row, text="Grid", variable=self.grid_enabled,
                        command=self.draw).pack(side="left", padx=3)
        ttk.Checkbutton(view_row, text="Snap", variable=self.snap_enabled).pack(side="left", padx=3)
        ttk.Checkbutton(view_row, text="Labels", variable=self.labels_enabled,
                        command=self.draw).pack(side="left", padx=3)
        ttk.Button(view_row, text="Load game icons", command=self.load_asset_zip).pack(side="right", padx=2)

        self.navigator_query_var.trace_add("write", lambda *_: self.schedule_navigator_refresh())
        self.navigator_query_var.trace_add("write", lambda *_: self.schedule_draw(120))
        panes = ttk.Panedwindow(self.root, orient="horizontal")
        panes.pack(fill="both", expand=True, padx=8, pady=(0, 6))
        self.navigator = ttk.Frame(panes, width=265, style="Panel.TFrame")
        panes.add(self.navigator, weight=0)
        self._build_navigator()
        graph_frame = ttk.Frame(panes, style="Panel.TFrame")
        self.canvas = tk.Canvas(graph_frame, bg=BG, highlightthickness=1,
                                highlightbackground="#293545", cursor="crosshair")
        self.canvas.pack(fill="both", expand=True, padx=1, pady=1)
        panes.add(graph_frame, weight=5)
        self.side = ttk.Frame(panes, width=355)
        panes.add(self.side, weight=0)
        self._build_inspector()
        self.status_var = tk.StringVar(value="")
        status = ttk.Label(self.root, textvariable=self.status_var, anchor="w",
                           padding=(10, 5), background="#111923", foreground=MUTED)
        status.pack(side="bottom", fill="x")
        self.canvas.bind("<Configure>", lambda _e: self.schedule_draw(30))
        self.canvas.bind("<ButtonPress-1>", self.on_mouse_down)
        self.canvas.bind("<Control-ButtonPress-1>", self.on_ctrl_mouse_down)
        self.canvas.bind("<B1-Motion>", self.on_mouse_drag)
        self.canvas.bind("<ButtonRelease-1>", self.on_mouse_up)
        self.canvas.bind("<ButtonPress-2>", self.start_pan)
        self.canvas.bind("<B2-Motion>", self.pan_drag)
        self.canvas.bind("<ButtonRelease-2>", self.on_mouse_up)
        self.canvas.bind("<ButtonPress-3>", self.start_pan)
        self.canvas.bind("<B3-Motion>", self.pan_drag)
        self.canvas.bind("<ButtonRelease-3>", self.on_mouse_up)
        self.canvas.bind("<MouseWheel>", self.on_wheel)
        self.canvas.bind("<Button-4>", lambda e: self.zoom_at(1.12, e.x, e.y))
        self.canvas.bind("<Button-5>", lambda e: self.zoom_at(0.89, e.x, e.y))
        self.canvas.bind("<Motion>", self.on_hover)

    def _build_navigator(self) -> None:
        head = ttk.Frame(self.navigator, style="Panel.TFrame", padding=(11, 10, 11, 6))
        head.pack(fill="x")
        ttk.Label(head, text="TREE NAVIGATOR", style="Title.TLabel").pack(anchor="w")
        self.navigator_count = ttk.Label(head, text="0 nodes", style="Muted.TLabel")
        self.navigator_count.pack(anchor="w", pady=(2, 7))
        search = ttk.Entry(head, textvariable=self.navigator_query_var)
        self.navigator_search = search
        search.pack(fill="x")
        search.bind("<Return>", lambda _e: self.find_next())
        self.node_list = ttk.Treeview(self.navigator, columns=("category",), show="tree headings",
                                      selectmode="browse")
        self.node_list.heading("#0", text="Node")
        self.node_list.heading("category", text="Group")
        self.node_list.column("#0", width=155, minwidth=110, stretch=True)
        self.node_list.column("category", width=88, minwidth=75, stretch=False)
        self.node_list.bind("<ButtonPress-1>", self._commit_focused_properties, add="+")
        for category, color in CATEGORY_COLORS.items():
            self.node_list.tag_configure(category, foreground=color)
        self.node_list.pack(fill="both", expand=True, padx=8, pady=(0, 8))
        self.node_list.bind("<<TreeviewSelect>>", self.on_navigator_select)
        filter_box = ttk.LabelFrame(self.navigator, text="Visible groups", padding=(8, 5))
        filter_box.pack(fill="x", padx=8, pady=(0, 8))
        quick = ttk.Frame(filter_box, style="Panel.TFrame")
        quick.grid(row=0, column=0, columnspan=2, sticky="ew", pady=(0, 4))
        ttk.Button(quick, text="All", command=lambda: self.set_all_categories(True)).pack(side="left")
        ttk.Button(quick, text="None", command=lambda: self.set_all_categories(False)).pack(side="left", padx=4)
        for index, category in enumerate(CATEGORIES):
            check = ttk.Checkbutton(filter_box, text=category.title(), variable=self.category_visible[category],
                                    command=self.on_category_visibility_changed)
            check.grid(row=1 + index // 2, column=index % 2, sticky="w", padx=2, pady=1)
        filter_box.columnconfigure(0, weight=1)
        filter_box.columnconfigure(1, weight=1)

    def _visible_categories(self) -> set[str]:
        return {category for category, variable in self.category_visible.items() if variable.get()}

    def _category_is_visible(self, category: str) -> bool:
        category = category.upper()
        return category not in self.category_visible or self.category_visible[category].get()

    def on_category_visibility_changed(self) -> None:
        self._minimap_sig = None
        self.refresh_navigator()
        self.draw()

    def set_all_categories(self, visible: bool) -> None:
        for variable in self.category_visible.values():
            variable.set(visible)
        self.on_category_visibility_changed()

    def schedule_navigator_refresh(self) -> None:
        if self._navigator_job is None:
            self._navigator_job = self.root.after(120, self._run_navigator_refresh)

    def _run_navigator_refresh(self) -> None:
        self._navigator_job = None
        self.refresh_navigator()

    def refresh_navigator(self) -> None:
        if not hasattr(self, "node_list"):
            return
        query = self.navigator_query_var.get().strip().casefold()
        matches = []
        for node in self.nodes():
            category = str(node.get("category", "COMBAT")).upper()
            haystack = f"{node.get('name', '')} {node.get('id', '')} {category} {node.get('type', '')}".casefold()
            if self._category_is_visible(category) and (not query or query in haystack):
                matches.append(node)
        self._navigator_syncing = True
        try:
            existing = self.node_list.get_children()
            if existing:
                self.node_list.delete(*existing)
            for node in sorted(matches, key=lambda item: (str(item.get("category", "")),
                                                          str(item.get("name", item.get("id", ""))).casefold())):
                node_id = str(node.get("id"))
                category = str(node.get("category", "COMBAT")).upper()
                self.node_list.insert("", "end", iid=node_id,
                                      text=str(node.get("name", node_id)), values=(category.title(),),
                                      tags=(category,))
            if self.primary and self.node_list.exists(self.primary):
                self.node_list.selection_set(self.primary)
                self.node_list.see(self.primary)
            self.navigator_count.configure(text=f"{len(matches)} shown / {len(self.nodes())} nodes")
            self._navigator_revision = self.revision
        finally:
            self._navigator_syncing = False

    def on_navigator_select(self, _event=None) -> None:
        if not self._navigator_syncing:
            selection = self.node_list.selection()
            # Programmatic selection mirroring can emit <<TreeviewSelect>> too.
            # Ignore that event once the navigator already reflects the canvas.
            if selection and selection[0] != self.primary:
                self.focus_node(selection[0])

    def focus_node(self, node_id: str) -> None:
        node = self.get_node(node_id)
        if not node:
            return
        self.selected = {node_id}
        self.primary = node_id
        cx, cy = center(node)
        self.pan_x = self.canvas.winfo_width() / 2 - cx * self.scale
        self.pan_y = self.canvas.winfo_height() / 2 - cy * self.scale
        self.refresh_inspector()
        self.draw()

    def focus_first_navigator_result(self) -> None:
        children = self.node_list.get_children()
        if children:
            self.focus_node(children[0])

    def focus_navigator_search(self) -> None:
        self.navigator_search.focus_set()
        self.navigator_search.selection_range(0, "end")

    def update_tool_state(self) -> None:
        if self.pan_mode.get():
            self.place_mode = False
            self.connect_mode = False
            self.connect_first = None
            self.place_button.configure(text="+ Node")
            self.connect_button.configure(text="Link")
            self.canvas.configure(cursor="fleur")
            self.set_status("Pan tool active. Drag the canvas to move around.")
        else:
            self.canvas.configure(cursor="crosshair")
            self.set_status("Select tool active. Drag nodes; hold Space or right-drag to pan.")

    def _build_ui(self) -> None:
        self._build_modern_ui()

    @staticmethod
    def _button(parent: tk.Misc, text: str, command) -> ttk.Button:
        return ttk.Button(parent, text=text, command=command)

    def _build_inspector(self) -> None:
        top = ttk.Frame(self.side, style="Panel.TFrame", padding=(12, 11, 12, 5))
        top.pack(fill="x")
        ttk.Label(top, text="NODE INSPECTOR", style="Title.TLabel").pack(anchor="w")
        self.selection_label = ttk.Label(top, text="No node selected", style="Muted.TLabel")
        self.selection_label.pack(anchor="w", pady=(3, 0))

        self.inspector_scroll = ScrollFrame(self.side)
        self.inspector_scroll.pack(fill="both", expand=True)
        body = self.inspector_scroll.body
        self.vars: dict[str, tk.StringVar] = {}
        self._property_input_widgets: list[tk.Widget] = []
        self._field(body, "Name", "name")
        self.name_entry = self._property_input_widgets[-1]
        self.vars["name"].trace_add("write", self._track_multi_name_edit)
        self._field(body, "Item icon ID", "iconItemId")
        self._field(body, "Texture path", "iconTexturePath")
        self._combo(body, "Node type", "type", list(NODE_TYPES))
        self._combo(body, "Category", "category", CATEGORIES)
        self._field(body, "Maximum rank", "maxRank", numeric=True)
        coords = ttk.Frame(body, style="Panel.TFrame")
        coords.pack(fill="x", padx=12, pady=3)
        ttk.Label(coords, text="X", style="Panel.TLabel").pack(side="left")
        self.vars["x"] = tk.StringVar()
        x_entry = ttk.Entry(coords, textvariable=self.vars["x"], width=9)
        x_entry.pack(side="left", padx=(5, 10))
        ttk.Label(coords, text="Y", style="Panel.TLabel").pack(side="left")
        self.vars["y"] = tk.StringVar()
        y_entry = ttk.Entry(coords, textvariable=self.vars["y"], width=9)
        y_entry.pack(side="left", padx=5)
        self._bind_property_commit(x_entry)
        self._bind_property_commit(y_entry)
        self.apply_properties_button = ttk.Button(body, text="Apply properties", command=self.apply_properties)
        self.apply_properties_button.pack(fill="x", padx=12, pady=(7, 10))

        ttk.Separator(body).pack(fill="x", padx=12, pady=5)
        ttk.Label(body, text="BONUSES", style="Title.TLabel").pack(anchor="w", padx=12, pady=(5, 3))
        self.bonus_table = ttk.Treeview(body, columns=("bonus", "value"), show="headings", height=5,
                                        selectmode="browse")
        self.bonus_table.heading("bonus", text="Bonus")
        self.bonus_table.heading("value", text="Per rank")
        self.bonus_table.column("bonus", width=205, stretch=True)
        self.bonus_table.column("value", width=78, stretch=False, anchor="e")
        self.bonus_table.pack(fill="x", padx=12, pady=4)
        bonus_buttons = ttk.Frame(body, style="Panel.TFrame")
        bonus_buttons.pack(fill="x", padx=10)
        ttk.Button(bonus_buttons, text="Add bonus", command=self.add_bonus).pack(side="left", padx=2)
        ttk.Button(bonus_buttons, text="Edit selected", command=self.edit_bonus).pack(side="left", padx=2)
        ttk.Button(bonus_buttons, text="Remove", command=self.remove_bonus).pack(side="left", padx=2)
        ttk.Label(body, text="Percentage bonuses are stored as fractions (0.05 = 5%).",
                  style="Muted.TLabel", wraplength=300).pack(anchor="w", padx=12, pady=(3, 9))

        ttk.Separator(body).pack(fill="x", padx=12, pady=5)
        ttk.Label(body, text="LINKS", style="Title.TLabel").pack(anchor="w", padx=12, pady=(5, 3))
        self.link_table = ttk.Treeview(body, columns=("other",), show="headings", height=7)
        self.link_table.heading("other", text="Connected node")
        self.link_table.column("other", width=280)
        self.link_table.pack(fill="x", padx=12, pady=4)
        ttk.Button(body, text="Remove selected link", command=self.remove_link).pack(
            fill="x", padx=12, pady=(2, 10))

        ttk.Separator(body).pack(fill="x", padx=12, pady=5)
        ttk.Label(body, text="OVERVIEW", style="Title.TLabel").pack(anchor="w", padx=12, pady=(5, 3))
        self.minimap = tk.Canvas(body, height=155, bg="#090e15", highlightthickness=1,
                                 highlightbackground="#334154", cursor="hand2")
        self.minimap.pack(fill="x", padx=12, pady=(3, 12))
        self.minimap.bind("<Button-1>", self.minimap_center)
        self.minimap.bind("<B1-Motion>", self.minimap_center)

    def _field(self, parent: tk.Misc, label: str, key: str, numeric: bool = False) -> None:
        row = ttk.Frame(parent, style="Panel.TFrame")
        row.pack(fill="x", padx=12, pady=3)
        ttk.Label(row, text=label, style="Panel.TLabel", width=12).pack(side="left")
        var = tk.StringVar()
        self.vars[key] = var
        entry = ttk.Entry(row, textvariable=var)
        entry.pack(side="left", fill="x", expand=True)
        self._bind_property_commit(entry)
        self._inspector_widgets.append(entry)

    def _combo(self, parent: tk.Misc, label: str, key: str, values: list[str]) -> None:
        row = ttk.Frame(parent, style="Panel.TFrame")
        row.pack(fill="x", padx=12, pady=3)
        ttk.Label(row, text=label, style="Panel.TLabel", width=12).pack(side="left")
        var = tk.StringVar()
        self.vars[key] = var
        combo = ttk.Combobox(row, textvariable=var, values=values, state="readonly")
        combo.pack(side="left", fill="x", expand=True)
        self._bind_property_commit(combo)
        combo.bind("<<ComboboxSelected>>", self._apply_properties_from_event, add="+")
        self._inspector_widgets.append(combo)

    def _bind_property_commit(self, widget: tk.Widget) -> None:
        widget.bind("<FocusOut>", self._schedule_property_commit, add="+")
        widget.bind("<Return>", self._apply_properties_from_event, add="+")
        self._property_input_widgets.append(widget)

    def _bind_keys(self) -> None:
        self.root.bind_all("<Control-s>", lambda _e: self.save())
        self.root.bind_all("<Control-o>", lambda _e: self.choose_open())
        self.root.bind_all("<Control-z>", lambda _e: self.undo())
        self.root.bind_all("<Control-y>", lambda _e: self.redo())
        self.root.bind_all("<Control-f>", lambda _e: self.focus_navigator_search())
        self.root.bind_all("<Delete>", self.delete_shortcut)
        self.root.bind_all("<Control-d>", self.duplicate_shortcut)
        self.root.bind_all("<Escape>", lambda _e: self.cancel_modes())
        self.root.bind_all("<KeyPress-space>", self.space_down)
        self.root.bind_all("<KeyRelease-space>", self.space_up)
        self.root.bind_all("<Left>", lambda _e: self.nudge(-10, 0))
        self.root.bind_all("<Right>", lambda _e: self.nudge(10, 0))
        self.root.bind_all("<Up>", lambda _e: self.nudge(0, -10))
        self.root.bind_all("<Down>", lambda _e: self.nudge(0, 10))

    def space_down(self, _event):
        self.space_held = True

    def space_up(self, _event):
        self.space_held = False

    def choose_open(self) -> None:
        filename = filedialog.askopenfilename(title="Open skill tree JSON",
            initialdir=self.path.parent if self.path else ROOT,
            filetypes=[("JSON files", "*.json"), ("All files", "*.*")])
        if filename:
            self.open_tree(Path(filename))

    def open_tree(self, path: Path, initial: bool = False) -> None:
        if not initial and not self.ask_save_if_dirty():
            return
        try:
            loaded = json.loads(path.read_text(encoding="utf-8-sig"))
            if not isinstance(loaded, dict) or not isinstance(loaded.get("nodes"), list):
                raise ValueError("Expected a JSON object with a nodes array.")
            loaded.setdefault("edges", [])
            loaded.setdefault("canvasWidth", 2400)
            loaded.setdefault("canvasHeight", 1600)
            loaded.setdefault("nextNodeNumber", 1)
            self.doc = loaded
            self.path = path
            self.selected.clear()
            self.primary = None
            self.undo_stack.clear()
            self.redo_stack.clear()
            self.dirty = False
            self.revision += 1
            self.root.title(f"Socket Reforge — {path.name}")
            self._update_document_header()
            self.fit_tree()
            self.root.after_idle(self.fit_tree)
            self.refresh_inspector()
            self.set_status(f"Opened {path} · {len(self.doc['nodes'])} nodes · {len(self.doc['edges'])} links")
        except (OSError, ValueError, json.JSONDecodeError) as exc:
            messagebox.showerror("Could not open tree", str(exc), parent=self.root)

    def ask_save_if_dirty(self) -> bool:
        if not self.dirty:
            return True
        answer = messagebox.askyesnocancel("Unsaved edits", "Save changes before continuing?", parent=self.root)
        if answer is None:
            return False
        if answer:
            return self.save()
        return True

    def save(self) -> bool:
        if not self.doc:
            return False
        try:
            payload = json.dumps(self.doc, ensure_ascii=False, indent=2) + "\n"
            temp = self.path.with_name(self.path.name + ".tmp")
            temp.write_text(payload, encoding="utf-8")
            temp.replace(self.path)
            self.dirty = False
            self.root.title(f"Socket Reforge — {self.path.name}")
            self._update_document_header()
            self.set_status(f"Saved {self.path}")
            return True
        except OSError as exc:
            messagebox.showerror("Could not save tree", str(exc), parent=self.root)
            return False

    def save_as(self) -> None:
        filename = filedialog.asksaveasfilename(title="Save skill tree as",
            initialdir=self.path.parent, initialfile=self.path.name,
            defaultextension=".json", filetypes=[("JSON files", "*.json")])
        if filename:
            old_path = self.path
            self.path = Path(filename)
            if not self.save():
                self.path = old_path

    def snapshot(self) -> str:
        return json.dumps(self.doc, ensure_ascii=False, separators=(",", ":"))

    def begin_change(self) -> None:
        self.undo_stack.append(self.snapshot())
        if len(self.undo_stack) > 100:
            self.undo_stack.pop(0)
        self.redo_stack.clear()
        self.dirty = True
        self.revision += 1
        self.root.title(f"Socket Reforge — {self.path.name} *")
        self._update_document_header()

    def _update_document_header(self) -> None:
        if hasattr(self, "file_label"):
            self.file_label.configure(text=self.path.name)
            self.dirty_label.configure(text="UNSAVED CHANGES" if self.dirty else "SAVED",
                                       foreground="#f0b45d" if self.dirty else "#72c995")

    def undo(self) -> None:
        if not self.undo_stack:
            return
        self.redo_stack.append(self.snapshot())
        self.doc = json.loads(self.undo_stack.pop())
        self.dirty = True
        self.revision += 1
        self._update_document_header()
        self.refresh_inspector()
        self.draw()
        self.set_status("Undo")

    def redo(self) -> None:
        if not self.redo_stack:
            return
        self.undo_stack.append(self.snapshot())
        self.doc = json.loads(self.redo_stack.pop())
        self.dirty = True
        self.revision += 1
        self._update_document_header()
        self.refresh_inspector()
        self.draw()
        self.set_status("Redo")

    def nodes(self) -> list[dict]:
        return self.doc.get("nodes", [])

    def node_map(self) -> dict[str, dict]:
        # Rebuilt only when the nodes list is replaced (open/undo/redo/delete) or
        # changes length (add/duplicate). Was rebuilt on every call, incl. every mouse move.
        nodes = self.nodes()
        if self._index_src is not nodes or self._index_len != len(nodes):
            self._index = {str(node.get("id")): node for node in nodes}
            self._index_src = nodes
            self._index_len = len(nodes)
        return self._index

    def get_node(self, node_id: str | None) -> dict | None:
        return self.node_map().get(str(node_id)) if node_id is not None else None

    def hit_node(self, sx: float, sy: float) -> dict | None:
        wx, wy = self.screen_to_world(sx, sy)
        candidates = []
        search_radius = max(size for size, _rank, _name in NODE_TYPES.values()) * self.scale / 2 + 8
        item_ids = self.canvas.find_overlapping(sx - search_radius, sy - search_radius,
                                                sx + search_radius, sy + search_radius)
        candidate_ids = set()
        for item_id in item_ids:
            tags = self.canvas.gettags(item_id)
            if "node" in tags:
                candidate_ids.update(tag for tag in tags if tag != "node" and tag != "scene")
        nodes = self.node_map()
        for node_id in candidate_ids:
            node = nodes.get(node_id)
            if not node:
                continue
            cx, cy = center(node)
            radius = max(8.0, node_size(node) / 2 + 5 / self.scale)
            distance = (cx - wx) ** 2 + (cy - wy) ** 2
            if distance <= radius * radius:
                candidates.append((distance, node))
        return min(candidates, key=lambda pair: pair[0])[1] if candidates else None

    def on_ctrl_mouse_down(self, event) -> str:
        self.on_mouse_down(event, force_ctrl=True)
        return "break"

    def on_mouse_down(self, event, force_ctrl: bool = False) -> None:
        if not self._commit_focused_properties():
            return
        self.canvas.focus_set()
        if self.pan_mode.get() or getattr(self, "space_held", False):
            self.start_pan(event)
            return
        node = self.hit_node(event.x, event.y)
        if self.place_mode:
            self.add_node_at(*self.screen_to_world(event.x, event.y))
            self.place_mode = False
            self.place_button.configure(text="+ Node")
            self.set_status("Node placed. Escape cancels placement.")
            return
        if self.connect_mode:
            if node:
                self.select(node["id"], additive=True)
                if self.connect_first is None:
                    self.connect_first = str(node["id"])
                    self.set_status("Choose the second node to create a link.")
                else:
                    self.connect_nodes(self.connect_first, str(node["id"]))
                    self.connect_first = None
            return
        if node:
            node_id = str(node.get("id"))
            ctrl = force_ctrl or bool(event.state & 0x0004)
            if ctrl:
                if node_id in self.selected:
                    self.selected.remove(node_id)
                    if self.primary == node_id:
                        self.primary = next(iter(self.selected), None)
                else:
                    self.selected.add(node_id)
                    self.primary = node_id
            elif node_id not in self.selected:
                self.selected = {node_id}
                self.primary = node_id
            else:
                self.primary = node_id
            self.drag_state = {"kind": "nodes", "start": (event.x, event.y),
                               "last": (event.x, event.y),
                               "moved": False,
                               "origin": {nid: (self.get_node(nid)["x"], self.get_node(nid)["y"])
                                          for nid in self.selected if self.get_node(nid)}}
            self.refresh_inspector()
            self.draw()
            return
        additive = bool(event.state & 0x0001) or force_ctrl or bool(event.state & 0x0004)
        if not additive:
            self.selected.clear()
            self.primary = None
            self.refresh_inspector()
        self.drag_state = {"kind": "select", "start": (event.x, event.y),
                           "additive": additive}
        self.draw()
        self.drag_state["box"] = self.canvas.create_rectangle(
            event.x, event.y, event.x, event.y, outline="#8bb7df",
            fill="#4684b0", stipple="gray25", tags="select-box")

    def on_mouse_drag(self, event) -> None:
        if not self.drag_state:
            return
        kind = self.drag_state["kind"]
        if kind == "pan":
            self.pan_drag(event)
        elif kind == "nodes":
            start_x, start_y = self.drag_state["start"]
            if not self.drag_state["moved"] and (event.x - start_x) ** 2 + (event.y - start_y) ** 2 < 16:
                return
            self.drag_state["moved"] = True
            last_x, last_y = self.drag_state["last"]
            for node_id in self.selected:
                self.canvas.move(node_id, event.x - last_x, event.y - last_y)
            self.drag_state["last"] = (event.x, event.y)
        elif kind == "select":
            self.drag_state["current"] = (event.x, event.y)
            x0, y0 = self.drag_state["start"]
            self.canvas.coords(self.drag_state["box"], x0, y0, event.x, event.y)

    def on_mouse_up(self, event) -> None:
        state = self.drag_state
        if not state:
            return
        if state["kind"] == "nodes":
            if state["moved"]:
                dx = (event.x - state["start"][0]) / self.scale
                dy = (event.y - state["start"][1]) / self.scale
                final = {nid: (round(x + dx), round(y + dy)) for nid, (x, y) in state["origin"].items()}
                if self.snap_enabled.get():
                    final = {nid: (round(x / 10) * 10, round(y / 10) * 10) for nid, (x, y) in final.items()}
                moved = any(final.get(nid) != xy for nid, xy in state["origin"].items())
                if moved:
                    self.begin_change()
                    for node_id, (x, y) in final.items():
                        node = self.get_node(node_id)
                        if node:
                            node["x"], node["y"] = x, y
                    self.refresh_inspector()
                    self.set_status("Moved selected node(s).")
        elif state["kind"] == "pan":
            self.drag_state = None
            self.draw()
            return
        elif state["kind"] == "select":
            x0, y0 = state["start"]
            xa, xb = sorted((x0, event.x))
            ya, yb = sorted((y0, event.y))
            if not state.get("additive"):
                self.selected = set()
            first_hit = None
            for node in self.nodes():
                if not self._category_is_visible(str(node.get("category", "COMBAT"))):
                    continue
                cx, cy = center(node)
                sx, sy = self.world_to_screen(cx, cy)
                if xa <= sx <= xb and ya <= sy <= yb:
                    node_id = str(node.get("id"))
                    self.selected.add(node_id)
                    if first_hit is None:
                        first_hit = node_id
            if self.primary not in self.selected:
                self.primary = first_hit or next(iter(self.selected), None)
            self.refresh_inspector()
            self.canvas.delete(state.get("box"))
        self.drag_state = None
        self.draw()

    def start_pan(self, event) -> None:
        self.drag_state = {"kind": "pan", "start": (event.x, event.y),
                           "last": (event.x, event.y)}

    def pan_drag(self, event) -> None:
        if self.drag_state and self.drag_state.get("kind") == "pan":
            last_x, last_y = self.drag_state["last"]
            dx, dy = event.x - last_x, event.y - last_y
            self.canvas.move("scene", dx, dy)
            self.pan_x += dx
            self.pan_y += dy
            self.drag_state["last"] = (event.x, event.y)

    def on_wheel(self, event) -> None:
        self.zoom_at(1.12 if event.delta > 0 else 0.89, event.x, event.y)

    def zoom_at(self, factor: float, sx: float | None = None, sy: float | None = None) -> None:
        if not hasattr(self, "canvas"):
            return
        sx = self.canvas.winfo_width() / 2 if sx is None else sx
        sy = self.canvas.winfo_height() / 2 if sy is None else sy
        wx, wy = self.screen_to_world(sx, sy)
        self.scale = min(4.0, max(0.025, self.scale * factor))
        self.pan_x = sx - wx * self.scale
        self.pan_y = sy - wy * self.scale
        self.schedule_draw()

    def screen_to_world(self, sx: float, sy: float) -> tuple[float, float]:
        return (sx - self.pan_x) / self.scale, (sy - self.pan_y) / self.scale

    def world_to_screen(self, wx: float, wy: float) -> tuple[float, float]:
        return wx * self.scale + self.pan_x, wy * self.scale + self.pan_y

    def fit_tree(self) -> None:
        visible_nodes = [node for node in self.nodes()
                         if self._category_is_visible(str(node.get("category", "COMBAT")))]
        if not hasattr(self, "canvas") or not visible_nodes:
            return
        width = max(1, self.canvas.winfo_width())
        height = max(1, self.canvas.winfo_height())
        boxes = []
        for node in visible_nodes:
            size = node_size(node)
            boxes.append((float(node.get("x", 0)), float(node.get("y", 0)),
                          float(node.get("x", 0)) + size, float(node.get("y", 0)) + size))
        margin = 100
        min_x = min(b[0] for b in boxes) - margin
        min_y = min(b[1] for b in boxes) - margin
        max_x = max(b[2] for b in boxes) + margin
        max_y = max(b[3] for b in boxes) + margin
        self.scale = min((width - 20) / max(1, max_x - min_x),
                         (height - 20) / max(1, max_y - min_y), 1.2)
        self.scale = max(0.025, self.scale)
        self.pan_x = (width - (max_x - min_x) * self.scale) / 2 - min_x * self.scale
        self.pan_y = (height - (max_y - min_y) * self.scale) / 2 - min_y * self.scale
        self.draw()

    def focus_selection(self) -> None:
        nodes = [node for node in self._selected_nodes()
                 if self._category_is_visible(str(node.get("category", "COMBAT")))]
        if not nodes:
            self.set_status("Select one or more visible nodes to focus the view.")
            return
        min_x = min(float(node.get("x", 0)) for node in nodes)
        min_y = min(float(node.get("y", 0)) for node in nodes)
        max_x = max(float(node.get("x", 0)) + node_size(node) for node in nodes)
        max_y = max(float(node.get("y", 0)) + node_size(node) for node in nodes)
        margin = 90
        width = max(1, self.canvas.winfo_width())
        height = max(1, self.canvas.winfo_height())
        span_x = max(1, max_x - min_x + margin * 2)
        span_y = max(1, max_y - min_y + margin * 2)
        self.scale = max(0.025, min(1.5, (width - 20) / span_x, (height - 20) / span_y))
        self.pan_x = (width - (max_x - min_x) * self.scale) / 2 - min_x * self.scale
        self.pan_y = (height - (max_y - min_y) * self.scale) / 2 - min_y * self.scale
        self.draw()

    def schedule_draw(self, delay: int = 15) -> None:
        """Coalesce bursts of redraw requests (wheel, resize, typing, minimap drag)."""
        if self._draw_job is None:
            self._draw_job = self.root.after(delay, self._run_scheduled_draw)

    def _run_scheduled_draw(self) -> None:
        self._draw_job = None
        self.draw()

    def draw(self) -> None:
        if not hasattr(self, "canvas") or not self.doc:
            return
        if self._navigator_revision != self.revision:
            self.refresh_navigator()
        if self._draw_job is not None:
            self.root.after_cancel(self._draw_job)
            self._draw_job = None
        c = self.canvas
        c.delete("all")
        self.active_photos.clear()
        self._draw_grid()
        nodes = self.node_map()
        world_left, world_top = self.screen_to_world(0, 0)
        world_right, world_bottom = self.screen_to_world(c.winfo_width(), c.winfo_height())
        visible_ids = set()
        for node_id, node in nodes.items():
            if not self._category_is_visible(str(node.get("category", "COMBAT"))):
                continue
            size = node_size(node)
            x, y = float(node.get("x", 0)), float(node.get("y", 0))
            if (x + size >= world_left and x <= world_right and
                    y + size >= world_top and y <= world_bottom):
                visible_ids.add(node_id)
        edge_draws = []
        for edge in self.doc.get("edges", []):
            first_id, second_id = str(edge.get("first")), str(edge.get("second"))
            first, second = nodes.get(first_id), nodes.get(second_id)
            if not first or not second:
                continue
            if (not self._category_is_visible(str(first.get("category", "COMBAT"))) or
                    not self._category_is_visible(str(second.get("category", "COMBAT")))):
                continue
            ax, ay = center(first)
            bx, by = center(second)
            if first_id not in visible_ids and second_id not in visible_ids:
                if (max(ax, bx) < world_left or min(ax, bx) > world_right or
                        max(ay, by) < world_top or min(ay, by) > world_bottom):
                    continue
            x1, y1 = self.world_to_screen(ax, ay)
            x2, y2 = self.world_to_screen(bx, by)
            category = str(first.get("category", "COMBAT")).upper()
            color = CATEGORY_COLORS.get(category, EDGE)
            selected_edge = (str(first.get("id")) in self.selected and str(second.get("id")) in self.selected)
            edge_draws.append((x1, y1, x2, y2, color, selected_edge))
        # Textured edges mean one stretched PhotoImage per edge; only worth it when
        # zoomed in on a small number of them. Otherwise plain canvas lines.
        textured = (self.scale >= EDGE_TEXTURE_MIN_SCALE
                    and len(edge_draws) <= EDGE_TEXTURE_MAX_EDGES)
        for edge_args in edge_draws:
            self._draw_edge(*edge_args, textured)
        query = self.navigator_query_var.get().strip().casefold()
        for node in self.nodes():
            if (str(node.get("id")) in visible_ids and
                    self._category_is_visible(str(node.get("category", "COMBAT")))):
                self._draw_node(node, query)
        c.addtag_all("scene")
        self.zoom_label.configure(text=f"{round(self.scale * 100)}%")
        self._draw_minimap()

    def _draw_grid(self) -> None:
        if not self.grid_enabled.get():
            return
        c = self.canvas
        x1, y1 = self.screen_to_world(0, 0)
        x2, y2 = self.screen_to_world(c.winfo_width(), c.winfo_height())
        step = 100 if self.scale >= .08 else 500
        start_x = math.floor(min(x1, x2) / step) * step
        start_y = math.floor(min(y1, y2) / step) * step
        for x in range(start_x, int(max(x1, x2)) + step, step):
            sx, _ = self.world_to_screen(x, 0)
            is_major = x % (step * 5) == 0
            c.create_line(sx, 0, sx, c.winfo_height(), fill="#1a2634" if is_major else "#101a25",
                          width=1, tags="grid")
        for y in range(start_y, int(max(y1, y2)) + step, step):
            _, sy = self.world_to_screen(0, y)
            is_major = y % (step * 5) == 0
            c.create_line(0, sy, c.winfo_width(), sy, fill="#1a2634" if is_major else "#101a25",
                          width=1, tags="grid")

    def _draw_node(self, node: dict, query: str) -> None:
        c = self.canvas
        typ = str(node.get("type", "SMALL")).upper()
        size_world = node_size(node)
        size = max(4, size_world * self.scale)
        x, y = self.world_to_screen(float(node.get("x", 0)), float(node.get("y", 0)))
        cx, cy = x + size / 2, y + size / 2
        node_id = str(node.get("id", ""))
        category = str(node.get("category", "COMBAT")).upper()
        color = CATEGORY_COLORS.get(category, "#8d9aaa")
        radius = size * .31
        fill = "#151e29" if typ == "PATH" else self._darken(color, .36)
        if size < LOD_DOT_PX:
            # Too small to see detail: one oval instead of frame + icon + rings.
            is_sel = node_id in self.selected
            r = max(2.0, size * .45)
            c.create_oval(cx - r, cy - r, cx + r, cy + r, fill=fill,
                          outline=ACCENT if is_sel else color, width=2 if is_sel else 1,
                          tags=("node", node_id))
            if (not is_sel and query and
                    query in (str(node.get("name", "")) + " " + node_id + " " + category).casefold()):
                c.create_oval(cx - r - 3, cy - r - 3, cx + r + 3, cy + r + 3,
                              outline="#6bd9a0", width=2, tags=("node", node_id))
            return
        c.create_oval(cx - radius, cy - radius, cx + radius, cy + radius,
                      fill=fill, outline=color, width=max(1, size * .035), tags=("node", node_id))
        suffix = "_Allocated" if node_id in self.selected and typ != "PATH" else ""
        texture_name = "SkillTreeNode_" + NODE_TYPES.get(typ, NODE_TYPES["SMALL"])[2] + suffix + ".png"
        frame = self._photo(PAGE_ASSETS / texture_name, size)
        if frame:
            self.active_photos.append(frame)
            c.create_image(cx, cy, image=frame, tags=("node", node_id))
        else:
            c.create_oval(x, y, x + size, y + size, outline=color, width=max(1, size * .09),
                          tags=("node", node_id))

        selected = node_id in self.selected
        if selected:
            c.create_oval(x - 3, y - 3, x + size + 3, y + size + 3,
                          outline=ACCENT, width=max(1.5, 2 * min(1.5, self.scale)), tags=("node", node_id))
        elif query and query in (str(node.get("name", "")) + " " + node_id + " " + category).casefold():
            c.create_oval(x - 3, y - 3, x + size + 3, y + size + 3,
                          outline="#6bd9a0", width=2, tags=("node", node_id))

        if typ != "PATH":
            item_photo = self._node_icon(node, size * .50)
            if item_photo:
                self.active_photos.append(item_photo)
                c.create_image(cx, cy, image=item_photo, tags=("node", node_id))
            elif size >= 13:
                glyph = {"SMALL": "•", "MEDIUM": "◆", "KEYSTONE": "✦", "START": "✚"}.get(typ, "•")
                c.create_text(cx, cy, text=glyph, fill="#f4e7bd", font=("Segoe UI Symbol", max(8, int(size * .32)), "bold"), tags=("node", node_id))
        if self.labels_enabled.get() and size > 10:
            c.create_text(cx, y + size + 3, text=str(node.get("name", node_id)), anchor="n",
                          fill="#b9c8d8", font=("Segoe UI", max(7, min(10, int(size * .18)))),
                          tags=("node", node_id))
        if selected and size > 8:
            c.create_text(cx, y - 5, text=str(node.get("maxRank", 1)), anchor="s",
                          fill=ACCENT, font=("Segoe UI", max(7, int(size * .18)), "bold"), tags=("node", node_id))

    @staticmethod
    def _darken(color: str, factor: float) -> str:
        try:
            values = [int(color[i:i + 2], 16) for i in (1, 3, 5)]
            return "#" + "".join(f"{int(v * factor):02x}" for v in values)
        except (ValueError, TypeError):
            return "#202630"

    @staticmethod
    def _ratio(value: float) -> Fraction:
        """Scale factor as a small fraction.

        Tk's zoom() builds a full intermediate image (source x numerator), so the
        old limit_denominator(128) could turn a small icon into a multi-megapixel
        temporary on every zoom step. Small numerators keep that cheap.
        """
        value = max(value, 1e-3)
        fraction = Fraction(value).limit_denominator(8 if value <= 1 else 4)
        return fraction if fraction > 0 else Fraction(1, max(1, round(1 / value)))

    def _photo(self, path: Path, target: float) -> tk.PhotoImage | None:
        target = max(1, int(round(target)))
        spath = str(path)
        key = (spath, target, target)
        cached = self.photo_cache.get(key)          # cache first: no filesystem hit
        if cached is not None:
            return cached
        if spath in self._missing_files or not path.is_file():
            self._missing_files.add(spath)
            return None
        try:
            original = self.file_photo_cache.get(spath)
            if original is None:
                original = tk.PhotoImage(master=self.root, file=spath)
                self.file_photo_cache[spath] = original
            fraction = self._ratio(target / max(1, original.width()))
            image = original.zoom(fraction.numerator).subsample(fraction.denominator)
            self._cache_photo(key, image)
            return image
        except tk.TclError:
            return None

    def _photo_sized(self, path: Path, target_w: float, target_h: float) -> tk.PhotoImage | None:
        width, height = max(1, int(round(target_w))), max(1, int(round(target_h)))
        key = (str(path), width, height)
        if key in self.photo_cache:
            return self.photo_cache[key]
        spath = str(path)
        if spath in self._missing_files or not path.is_file():
            self._missing_files.add(spath)
            return None
        try:
            original = self.file_photo_cache.get(spath)
            if original is None:
                original = tk.PhotoImage(master=self.root, file=spath)
                self.file_photo_cache[spath] = original
            fx = self._ratio(width / max(1, original.width()))
            fy = self._ratio(height / max(1, original.height()))
            image = original.zoom(fx.numerator, fy.numerator).subsample(
                fx.denominator, fy.denominator)
            self._cache_photo(key, image)
            return image
        except tk.TclError:
            return None

    def _draw_edge(self, x1: float, y1: float, x2: float, y2: float,
                   fallback_color: str, selected: bool, textured: bool = True) -> None:
        dx, dy = x2 - x1, y2 - y1
        ax, ay = abs(dx), abs(dy)
        if ay < max(2.0, ax * .04):
            orientation = "Horizontal"
            texture = "SkillTreeEdge_Editor_Horizontal.png"
            target_w, target_h = max(2, ax), max(1, self.scale * 6)
        elif ax < max(2.0, ay * .04):
            orientation = "Vertical"
            texture = "SkillTreeEdge_Editor_Vertical.png"
            target_w, target_h = max(1, self.scale * 6), max(2, ay)
        else:
            orientation = "DiagonalDown" if dx * dy >= 0 else "DiagonalUp"
            texture = f"SkillTreeEdge_Editor_{orientation}.png"
            target_w, target_h = max(2, ax), max(2, ay)
        image = (self._photo_sized(PAGE_ASSETS / texture, target_w, target_h)
                 if textured else None)
        if selected:
            self.canvas.create_line(x1, y1, x2, y2, fill=ACCENT,
                                    width=max(2, min(9, self.scale * 8)), tags="edge-selected")
        if image:
            self.active_photos.append(image)
            self.canvas.create_image((x1 + x2) / 2, (y1 + y2) / 2, image=image, tags="edge")
        else:
            self.canvas.create_line(x1, y1, x2, y2, fill=fallback_color,
                                    width=max(1, min(8, self.scale * 5)),
                                    capstyle=tk.ROUND, tags="edge")

    def _cache_photo(self, key: object, image: tk.PhotoImage) -> None:
        self.photo_cache[key] = image
        # Keep zoomed variants bounded. active_photos keeps this frame's visible
        # images alive even if an old cache entry is evicted during rendering.
        while len(self.photo_cache) > 1400:
            self.photo_cache.pop(next(iter(self.photo_cache)))

    def _resolve_texture(self, texture: str) -> Path | None:
        """Resolve an icon texture path once (resolve/is_file are slow, esp. on Windows)."""
        if texture in self._texture_paths:
            return self._texture_paths[texture]
        found = None
        # Some saved paths are written relative to the Pages directory.
        for base in (CUSTOM_UI, PAGE_ASSETS):
            try:
                candidate = (base / texture).resolve()
                candidate.relative_to(base.resolve())
            except (ValueError, OSError):
                continue
            if candidate.is_file():
                found = candidate
                break
        self._texture_paths[texture] = found
        return found

    def _node_icon(self, node: dict, target: float) -> tk.PhotoImage | None:
        texture = str(node.get("iconTexturePath", "") or "").replace("\\", "/").strip()
        if texture:
            path = self._resolve_texture(texture)
            if path:
                return self._photo(path, target)
        item_id = str(node.get("iconItemId", "") or "")
        if item_id and self.asset_zip and item_id.casefold() in self.zip_icon_entries:
            member = self.zip_icon_entries[item_id.casefold()]
            cache_key = f"zip:{member}:{round(target)}"
            if cache_key in self.photo_cache:
                return self.photo_cache[cache_key]
            try:
                original = self.file_photo_cache.get("zip:" + member)
                if original is None:        # decode each icon once, not once per zoom level
                    data = base64.b64encode(self.asset_zip.read(member))
                    original = tk.PhotoImage(master=self.root, data=data)
                    self.file_photo_cache["zip:" + member] = original
                fraction = self._ratio(max(1, int(round(target))) / max(1, original.width()))
                image = original.zoom(fraction.numerator).subsample(fraction.denominator)
                self._cache_photo(cache_key, image)
                return image
            except (KeyError, tk.TclError, OSError):
                return None
        return None

    def _draw_minimap(self) -> None:
        if not hasattr(self, "minimap") or not self.nodes():
            return
        c = self.minimap
        width = max(1, c.winfo_width())
        height = max(1, c.winfo_height())
        signature = (self.revision, len(self.nodes()), width, height,
                     tuple(sorted(self._visible_categories())))
        if signature != self._minimap_sig:
            self._minimap_sig = signature
            self._build_minimap_static(c, width, height)
        self._draw_minimap_viewport(c)

    def _build_minimap_static(self, c: tk.Canvas, width: int, height: int) -> None:
        c.delete("all")
        visible_nodes = [n for n in self.nodes()
                         if self._category_is_visible(str(n.get("category", "COMBAT")))]
        if not visible_nodes:
            self._minimap_transform = None
            return
        xs = [float(n.get("x", 0)) + node_size(n) / 2 for n in visible_nodes]
        ys = [float(n.get("y", 0)) + node_size(n) / 2 for n in visible_nodes]
        min_x, max_x = min(xs), max(xs)
        min_y, max_y = min(ys), max(ys)
        span_x, span_y = max(1, max_x - min_x), max(1, max_y - min_y)
        factor = max(.0001, min(max(1, width - 14) / span_x, max(1, height - 14) / span_y))
        offset_x = (width - span_x * factor) / 2 - min_x * factor
        offset_y = (height - span_y * factor) / 2 - min_y * factor
        def mini_point(wx: float, wy: float) -> tuple[float, float]:
            return wx * factor + offset_x, wy * factor + offset_y
        index = self.node_map()
        for edge in self.doc.get("edges", []):
            a, b = index.get(str(edge.get("first"))), index.get(str(edge.get("second")))
            if (a and b and self._category_is_visible(str(a.get("category", "COMBAT"))) and
                    self._category_is_visible(str(b.get("category", "COMBAT")))):
                c.create_line(*mini_point(*center(a)), *mini_point(*center(b)), fill="#405064", width=1)
        for node in visible_nodes:
            x, y = mini_point(*center(node))
            color = CATEGORY_COLORS.get(str(node.get("category", "")).upper(), "#8290a1")
            c.create_oval(x - 2, y - 2, x + 2, y + 2, fill=color, outline="")
        self._minimap_transform = (factor, offset_x, offset_y)

    def _draw_minimap_viewport(self, c: tk.Canvas) -> None:
        transform = getattr(self, "_minimap_transform", None)
        if not transform:
            return
        factor, offset_x, offset_y = transform
        c.delete("sel")
        index = self.node_map()
        for node_id in self.selected:
            node = index.get(node_id)
            if node and self._category_is_visible(str(node.get("category", "COMBAT"))):
                cx, cy = center(node)
                x, y = cx * factor + offset_x, cy * factor + offset_y
                c.create_oval(x - 2.5, y - 2.5, x + 2.5, y + 2.5, fill=ACCENT, outline="", tags="sel")
        c.delete("view")
        vx1, vy1 = self.screen_to_world(0, 0)
        vx2, vy2 = self.screen_to_world(self.canvas.winfo_width(), self.canvas.winfo_height())
        c.create_rectangle(vx1 * factor + offset_x, vy1 * factor + offset_y,
                           vx2 * factor + offset_x, vy2 * factor + offset_y,
                           outline="#e4edf7", width=1, tags="view")

    def minimap_center(self, event) -> None:
        if not self.nodes() or not hasattr(self, "_minimap_transform"):
            return
        factor, ox, oy = self._minimap_transform
        wx, wy = (event.x - ox) / factor, (event.y - oy) / factor
        self.pan_x = self.canvas.winfo_width() / 2 - wx * self.scale
        self.pan_y = self.canvas.winfo_height() / 2 - wy * self.scale
        self.schedule_draw()

    def on_hover(self, event) -> None:
        now = time.monotonic()
        if now - self._last_hover < 0.04:
            return
        self._last_hover = now
        node = self.hit_node(event.x, event.y)
        if node:
            self.canvas.configure(cursor="hand2")
            self.set_status(f"{node.get('name', node.get('id'))} · {node.get('type')} · {node.get('category')} · "
                            f"{node.get('id')}   |   Drag to move · Ctrl-click to multi-select")
        else:
            self.canvas.configure(cursor="crosshair" if not self.place_mode else "plus")

    def select(self, node_id: str, additive: bool = False) -> None:
        if additive:
            self.selected.add(node_id)
        else:
            self.selected = {node_id}
        self.primary = node_id
        self.refresh_inspector()
        self.draw()

    def refresh_inspector(self) -> None:
        node = self.get_node(self.primary)
        self.selection_label.configure(text=(f"{len(self.selected)} selected · {node.get('id')}" if node else
                                              (f"{len(self.selected)} selected" if self.selected else "No node selected")))
        self._loading_fields = True
        for key, var in self.vars.items():
            var.set(str(node.get(key, "")) if node else "")
        for child in self.bonus_table.get_children():
            self.bonus_table.delete(child)
        bonuses = (node or {}).get("bonuses") or []
        if node and not bonuses and node.get("bonus"):
            bonuses = [{"bonus": node.get("bonus"), "perRank": node.get("perRank", 0)}]
        for i, bonus in enumerate(bonuses):
            self.bonus_table.insert("", "end", iid=str(i), values=(bonus.get("bonus", ""), bonus.get("perRank", 0)))
        for item in self.link_table.get_children():
            self.link_table.delete(item)
        if node:
            node_id = str(node.get("id"))
            names = self.node_map()
            for i, edge in enumerate(self.doc.get("edges", [])):
                first, second = str(edge.get("first")), str(edge.get("second"))
                if first == node_id or second == node_id:
                    other = second if first == node_id else first
                    connected = names.get(other, {})
                    label = f"{connected.get('name', other)}  ·  {connected.get('type', '')}  ·  {other}"
                    self.link_table.insert("", "end", iid=f"edge{i}", values=(label,))
        multi_selected = len(self.selected) > 1
        state = "normal" if node and len(self.selected) == 1 else "disabled"
        for widget in self._inspector_widgets:
            try:
                widget.configure(state="normal" if multi_selected and widget is self.name_entry else state)
            except tk.TclError:
                pass
        self.apply_properties_button.configure(
            text="Apply name to selection" if multi_selected else "Apply properties",
            state="normal" if node and (multi_selected or len(self.selected) == 1) else "disabled",
        )
        self._loading_fields = False
        self._multi_name_pending = False
        arrange_state = "normal" if len(self.selected) >= 2 else "disabled"
        for button in getattr(self, "arrange_buttons", []):
            button.configure(state=arrange_state)
        if hasattr(self, "node_list"):
            self._navigator_syncing = True
            try:
                current = self.node_list.selection()
                if self.primary and self.node_list.exists(self.primary):
                    if current != (self.primary,):
                        self.node_list.selection_set(self.primary)
                    self.node_list.see(self.primary)
                elif current:
                    self.node_list.selection_remove(*current)
            finally:
                self._navigator_syncing = False

    def _schedule_property_commit(self, _event=None) -> None:
        if self._loading_fields or not self.primary:
            return
        if len(self.selected) > 1 and not self._multi_name_pending:
            return
        self.root.after_idle(self._auto_apply_properties)

    def _commit_focused_properties(self, _event=None) -> bool:
        if self.root.focus_get() not in self._property_input_widgets:
            return True
        if not self.primary:
            return True
        if len(self.selected) > 1:
            if self.root.focus_get() is self.name_entry and self._multi_name_pending:
                return self._apply_selected_names()
            return True
        if len(self.selected) != 1:
            return True
        return self.apply_properties()

    def _apply_properties_from_event(self, _event=None) -> str:
        if len(self.selected) > 1:
            self._apply_selected_names(force=True)
        else:
            self.apply_properties()
        return "break"

    def _auto_apply_properties(self) -> None:
        if self._loading_fields or not self.primary:
            return
        if len(self.selected) > 1:
            if self._multi_name_pending:
                self._apply_selected_names()
            return
        if len(self.selected) != 1:
            return
        try:
            int(self.vars["maxRank"].get())
            x, y = float(self.vars["x"].get()), float(self.vars["y"].get())
            if not math.isfinite(x) or not math.isfinite(y):
                return
        except (ValueError, OverflowError):
            self.set_status("Finish entering a valid rank and coordinates to apply properties.")
            return
        self.apply_properties(silent=True)

    def apply_properties(self, silent: bool = False) -> bool:
        if len(self.selected) > 1:
            return self._apply_selected_names(force=True)
        node = self.get_node(self.primary)
        if not node or len(self.selected) != 1:
            return False
        if self._property_values_match_node(node):
            return True
        try:
            max_rank = max(1, int(self.vars["maxRank"].get()))
            x, y = int(round(float(self.vars["x"].get()))), int(round(float(self.vars["y"].get())))
        except (ValueError, OverflowError):
            if not silent:
                messagebox.showerror("Invalid value", "Maximum rank and coordinates must be numbers.", parent=self.root)
            else:
                self.set_status("Properties not applied: rank and coordinates must be numbers.")
            return False
        typ = self.vars["type"].get().upper()
        category = self.vars["category"].get().upper()
        if typ not in NODE_TYPES or category not in CATEGORIES:
            messagebox.showerror("Invalid value", "Choose a valid node type and category.", parent=self.root)
            return
        self.begin_change()
        old_type = str(node.get("type", "SMALL")).upper()
        node.update({
            "name": self.vars["name"].get().strip() or str(node.get("id", "Node")),
            "iconItemId": self.vars["iconItemId"].get().strip(),
            "iconTexturePath": self.vars["iconTexturePath"].get().strip().replace("\\", "/"),
            "type": typ, "category": category, "maxRank": max_rank, "x": x, "y": y,
        })
        if typ == "PATH":
            node["iconItemId"] = ""
            node["iconTexturePath"] = ""
        elif old_type != typ and old_type in NODE_TYPES and max_rank == NODE_TYPES[old_type][1]:
            node["maxRank"] = NODE_TYPES[typ][1]
        self.refresh_inspector()
        self.draw()
        self.set_status("Node properties applied.")
        return True

    def _track_multi_name_edit(self, *_args) -> None:
        if not self._loading_fields and len(self.selected) > 1:
            self._multi_name_pending = True

    def _apply_selected_names(self, force: bool = False) -> bool:
        if len(self.selected) <= 1 or (not force and not self._multi_name_pending):
            return True
        name = self.vars["name"].get().strip()
        if not name:
            self._multi_name_pending = False
            self.set_status("Enter a name before applying it to the selected nodes.")
            return True

        nodes = self._selected_nodes()
        changed_nodes = [node for node in nodes if node.get("name") != name]
        self._multi_name_pending = False
        if not changed_nodes:
            return True

        self.begin_change()
        for node in changed_nodes:
            node["name"] = name
        self.refresh_inspector()
        self.draw()
        self.set_status(f"Renamed {len(changed_nodes)} selected node(s) to {name}.")
        return True

    def _property_values_match_node(self, node: dict) -> bool:
        try:
            max_rank = max(1, int(self.vars["maxRank"].get()))
            x_value, y_value = float(self.vars["x"].get()), float(self.vars["y"].get())
            if not math.isfinite(x_value) or not math.isfinite(y_value):
                return False
            x, y = int(round(x_value)), int(round(y_value))
        except (ValueError, OverflowError):
            return False

        typ = self.vars["type"].get().upper()
        category = self.vars["category"].get().upper()
        old_type = str(node.get("type", "SMALL")).upper()
        if typ not in NODE_TYPES or category not in CATEGORIES:
            return False
        if old_type != typ and old_type in NODE_TYPES and max_rank == NODE_TYPES[old_type][1]:
            max_rank = NODE_TYPES[typ][1]
        icon_id = "" if typ == "PATH" else self.vars["iconItemId"].get().strip()
        texture_path = "" if typ == "PATH" else self.vars["iconTexturePath"].get().strip().replace("\\", "/")
        return (
            node.get("name") == (self.vars["name"].get().strip() or str(node.get("id", "Node")))
            and node.get("iconItemId") == icon_id
            and node.get("iconTexturePath") == texture_path
            and old_type == typ
            and str(node.get("category", "")).upper() == category
            and int(node.get("maxRank", 1)) == max_rank
            and int(round(float(node.get("x", 0)))) == x
            and int(round(float(node.get("y", 0)))) == y
        )

    def add_node_at(self, wx: float, wy: float) -> None:
        number = int(self.doc.get("nextNodeNumber", 1))
        existing = {str(n.get("id")) for n in self.nodes()}
        while f"edit_node_{number:03d}" in existing:
            number += 1
        self.begin_change()
        self.doc["nextNodeNumber"] = number + 1
        size = NODE_TYPES["SMALL"][0]
        x, y = round(wx - size / 2), round(wy - size / 2)
        if self.snap_enabled.get():
            x, y = round(x / 10) * 10, round(y / 10) * 10
        node = {
            "id": f"edit_node_{number:03d}", "name": f"Node {number}",
            "iconItemId": "Weapon_Sword_Copper", "iconTexturePath": "", "type": "SMALL",
            "category": "COMBAT", "bonus": "DAMAGE_PERCENT", "perRank": 0.005,
            "bonuses": [{"bonus": "DAMAGE_PERCENT", "perRank": 0.005}],
            "selectedBonusIndex": 0, "maxRank": 4,
            "x": x,
            "y": y,
        }
        self.nodes().append(node)
        self.selected = {node["id"]}
        self.primary = node["id"]
        self.refresh_inspector()
        self.draw()
        self.set_status(f"Created {node['id']}. Edit details in the inspector.")

    def toggle_place_mode(self) -> None:
        self.place_mode = not self.place_mode
        self.connect_mode = False
        self.pan_mode.set(False)
        self.connect_first = None
        self.set_status("Click the canvas to place a node. Press Escape to cancel." if self.place_mode else "Placement canceled.")
        self.canvas.configure(cursor="plus" if self.place_mode else "crosshair")
        self.place_button.configure(text="Placing..." if self.place_mode else "+ Node")
        self.connect_button.configure(text="Link")

    def toggle_connect_mode(self) -> None:
        self.connect_mode = not self.connect_mode
        self.place_mode = False
        self.pan_mode.set(False)
        self.connect_first = None
        self.place_button.configure(text="+ Node")
        self.connect_button.configure(text="Linking..." if self.connect_mode else "Link")
        self.set_status("Click two nodes in sequence to create a link. Escape cancels." if self.connect_mode else "Link mode off.")

    def cancel_modes(self) -> None:
        self.place_mode = False
        self.connect_mode = False
        self.pan_mode.set(False)
        self.connect_first = None
        self.place_button.configure(text="+ Node")
        self.connect_button.configure(text="Link")
        self.canvas.configure(cursor="crosshair")
        self.set_status("Tool canceled.")

    def connect_nodes(self, first: str, second: str) -> None:
        if first == second:
            self.set_status("A node cannot link to itself.")
            return
        if not self.get_node(first) or not self.get_node(second):
            return
        key = edge_key(first, second)
        if any(edge_key(str(e.get("first")), str(e.get("second"))) == key for e in self.doc.get("edges", [])):
            self.set_status("Those nodes are already linked.")
            return
        self.begin_change()
        self.doc.setdefault("edges", []).append({"first": first, "second": second})
        self.selected = {first, second}
        self.primary = second
        self.refresh_inspector()
        self.draw()
        self.set_status(f"Linked {first} ↔ {second}.")

    def toggle_connect_for_selected(self) -> None:
        ids = list(self.selected)
        if len(ids) == 2:
            self.connect_nodes(ids[0], ids[1])
        else:
            self.toggle_connect_mode()

    def delete_selection(self) -> None:
        if not self.selected:
            return
        if not messagebox.askyesno("Delete selection", f"Delete {len(self.selected)} node(s) and their links?", parent=self.root):
            return
        doomed = set(self.selected)
        self.begin_change()
        self.doc["nodes"] = [n for n in self.nodes() if str(n.get("id")) not in doomed]
        self.doc["edges"] = [e for e in self.doc.get("edges", [])
                              if str(e.get("first")) not in doomed and str(e.get("second")) not in doomed]
        self.selected.clear()
        self.primary = None
        self.refresh_inspector()
        self.draw()
        self.set_status(f"Deleted {len(doomed)} node(s) and related links.")

    def duplicate_selection(self) -> None:
        selected_nodes = [copy.deepcopy(self.get_node(nid)) for nid in self.selected if self.get_node(nid)]
        if not selected_nodes:
            return
        self.begin_change()
        number = int(self.doc.get("nextNodeNumber", 1))
        new_nodes = []
        remap = {}
        for source in selected_nodes:
            while f"edit_node_{number:03d}" in self.node_map():
                number += 1
            new_id = f"edit_node_{number:03d}"
            number += 1
            remap[str(source["id"])] = new_id
            source["id"] = new_id
            source["name"] = f"{source.get('name', 'Node')} Copy"
            source["x"] = int(source.get("x", 0)) + 60
            source["y"] = int(source.get("y", 0)) + 60
            new_nodes.append(source)
        self.doc["nextNodeNumber"] = number
        self.nodes().extend(new_nodes)
        for edge in list(self.doc.get("edges", [])):
            first, second = str(edge.get("first")), str(edge.get("second"))
            if first in remap and second in remap:
                self.doc["edges"].append({"first": remap[first], "second": remap[second]})
        self.selected = set(remap.values())
        self.primary = next(iter(self.selected), None)
        self.refresh_inspector()
        self.draw()
        self.set_status(f"Duplicated {len(new_nodes)} node(s).")

    def nudge(self, dx: int, dy: int) -> None:
        focus = self.root.focus_get()
        if not self.selected or isinstance(focus, (ttk.Entry, ttk.Combobox, tk.Entry, tk.Text)):
            return
        self.begin_change()
        for node_id in self.selected:
            node = self.get_node(node_id)
            if node:
                node["x"] = int(node.get("x", 0)) + dx
                node["y"] = int(node.get("y", 0)) + dy
        self.refresh_inspector()
        self.draw()

    def _selected_nodes(self) -> list[dict]:
        return [node for node in self.nodes() if str(node.get("id")) in self.selected]

    def _apply_layout(self, positions: dict[str, tuple[int, int]], message: str) -> None:
        nodes = self.node_map()
        changed = any(node_id in nodes and
                      (int(nodes[node_id].get("x", 0)), int(nodes[node_id].get("y", 0))) != position
                      for node_id, position in positions.items())
        if not changed:
            return
        self.begin_change()
        for node_id, (x, y) in positions.items():
            node = nodes.get(node_id)
            if node:
                node["x"], node["y"] = x, y
        self.refresh_inspector()
        self.draw()
        self.set_status(message)

    def align_horizontal(self) -> None:
        """Align selected node centers to one horizontal row."""
        nodes = self._selected_nodes()
        if len(nodes) < 2:
            return
        reference = self.get_node(self.primary) or nodes[0]
        target_y = center(reference)[1]
        positions = {str(node["id"]): (int(round(float(node.get("x", 0)))),
                                        int(round(target_y - node_size(node) / 2)))
                     for node in nodes}
        self._apply_layout(positions, "Aligned selected nodes to a row.")

    def align_vertical(self) -> None:
        """Align selected node centers to one vertical column."""
        nodes = self._selected_nodes()
        if len(nodes) < 2:
            return
        reference = self.get_node(self.primary) or nodes[0]
        target_x = center(reference)[0]
        positions = {str(node["id"]): (int(round(target_x - node_size(node) / 2)),
                                        int(round(float(node.get("y", 0)))))
                     for node in nodes}
        self._apply_layout(positions, "Aligned selected nodes to a column.")

    def distribute_horizontal(self) -> None:
        """Space three or more selected nodes evenly by their center points on X."""
        nodes = self._selected_nodes()
        if len(nodes) < 3:
            self.set_status("Select at least three nodes to distribute spacing.")
            return
        nodes.sort(key=lambda node: center(node)[0])
        first_x, last_x = center(nodes[0])[0], center(nodes[-1])[0]
        step = (last_x - first_x) / (len(nodes) - 1)
        positions = {}
        for index, node in enumerate(nodes):
            x = int(round(first_x + step * index - node_size(node) / 2))
            positions[str(node["id"])] = (x, int(round(float(node.get("y", 0)))))
        self._apply_layout(positions, "Distributed selected nodes evenly on X.")

    def distribute_vertical(self) -> None:
        """Space three or more selected nodes evenly by their center points on Y."""
        nodes = self._selected_nodes()
        if len(nodes) < 3:
            self.set_status("Select at least three nodes to distribute spacing.")
            return
        nodes.sort(key=lambda node: center(node)[1])
        first_y, last_y = center(nodes[0])[1], center(nodes[-1])[1]
        step = (last_y - first_y) / (len(nodes) - 1)
        positions = {}
        for index, node in enumerate(nodes):
            y = int(round(first_y + step * index - node_size(node) / 2))
            positions[str(node["id"])] = (int(round(float(node.get("x", 0)))), y)
        self._apply_layout(positions, "Distributed selected nodes evenly on Y.")

    def flip_horizontal(self) -> None:
        """Mirror selected nodes left-to-right across their bounding box center."""
        self._flip_selection("x")

    def flip_vertical(self) -> None:
        """Mirror selected nodes top-to-bottom across their bounding box center."""
        self._flip_selection("y")

    def _flip_selection(self, axis: str) -> None:
        nodes = self._selected_nodes()
        if len(nodes) < 2:
            return

        if axis == "x":
            low = min(float(node.get("x", 0)) for node in nodes)
            high = max(float(node.get("x", 0)) + node_size(node) for node in nodes)
            positions = {}
            for node in nodes:
                x = int(round(low + high - float(node.get("x", 0)) - node_size(node)))
                y = int(round(float(node.get("y", 0))))
                positions[str(node["id"])] = (x, y)
            self._apply_layout(positions, "Flipped selected nodes horizontally.")
        else:
            low = min(float(node.get("y", 0)) for node in nodes)
            high = max(float(node.get("y", 0)) + node_size(node) for node in nodes)
            positions = {}
            for node in nodes:
                x = int(round(float(node.get("x", 0))))
                y = int(round(low + high - float(node.get("y", 0)) - node_size(node)))
                positions[str(node["id"])] = (x, y)
            self._apply_layout(positions, "Flipped selected nodes vertically.")

    def delete_shortcut(self, _event=None):
        if not isinstance(self.root.focus_get(), (ttk.Entry, ttk.Combobox, tk.Entry, tk.Text)):
            self.delete_selection()

    def duplicate_shortcut(self, _event=None):
        if not isinstance(self.root.focus_get(), (ttk.Entry, ttk.Combobox, tk.Entry, tk.Text)):
            self.duplicate_selection()

    def add_bonus(self) -> None:
        if not self.primary or len(self.selected) != 1:
            return
        bonus = self._bonus_dialog("Add bonus")
        if not bonus:
            return
        self.begin_change()
        node = self.get_node(self.primary)
        node.setdefault("bonuses", []).append(bonus)
        self._sync_legacy_bonus_fields(node)
        self.refresh_inspector()

    def edit_bonus(self) -> None:
        node = self.get_node(self.primary)
        selection = self.bonus_table.selection()
        if not node or not selection:
            return
        index = int(selection[0])
        entries = node.get("bonuses") or [{"bonus": node.get("bonus"), "perRank": node.get("perRank", 0)}]
        if not (0 <= index < len(entries)):
            return
        edited = self._bonus_dialog("Edit bonus", entries[index])
        if edited:
            self.begin_change()
            if not node.get("bonuses"):
                node["bonuses"] = entries
            node["bonuses"][index] = edited
            self._sync_legacy_bonus_fields(node)
            self.refresh_inspector()

    def remove_bonus(self) -> None:
        node = self.get_node(self.primary)
        selection = self.bonus_table.selection()
        if not node or not selection:
            return
        index = int(selection[0])
        entries = node.get("bonuses") or [{"bonus": node.get("bonus"), "perRank": node.get("perRank", 0)}]
        if not 0 <= index < len(entries):
            return
        if len(entries) <= 1:
            self.set_status("Keep at least one bonus on each node.")
            return
        self.begin_change()
        entries.pop(index)
        node["bonuses"] = entries
        self._sync_legacy_bonus_fields(node)
        self.refresh_inspector()

    def _bonus_dialog(self, title: str, existing: dict | None = None) -> dict | None:
        dialog = tk.Toplevel(self.root)
        dialog.withdraw()
        dialog.title(title)
        dialog.configure(bg=PANEL)
        dialog.transient(self.root)
        dialog.resizable(False, False)
        ttk.Label(dialog, text="Bonus", style="Panel.TLabel").grid(row=0, column=0, padx=12, pady=12)
        bonus_var = tk.StringVar(value=str((existing or {}).get("bonus", "DAMAGE_PERCENT")))
        ttk.Combobox(dialog, textvariable=bonus_var, values=BONUSES, state="readonly", width=34).grid(
            row=0, column=1, padx=12, pady=12)
        ttk.Label(dialog, text="Per rank", style="Panel.TLabel").grid(row=1, column=0, padx=12, pady=8)
        value_var = tk.StringVar(value=str((existing or {}).get("perRank", 0.005)))
        ttk.Entry(dialog, textvariable=value_var, width=16).grid(row=1, column=1, sticky="w", padx=12, pady=8)
        result: list[dict | None] = [None]
        def accept():
            try:
                value = float(value_var.get())
                if not math.isfinite(value):
                    raise ValueError
            except ValueError:
                messagebox.showerror("Invalid amount", "Enter a finite number.", parent=dialog)
                return
            result[0] = {"bonus": bonus_var.get(), "perRank": value}
            dialog.destroy()
        buttons = ttk.Frame(dialog)
        buttons.grid(row=2, column=0, columnspan=2, pady=12)
        ttk.Button(buttons, text="Apply", command=accept).pack(side="left", padx=5)
        ttk.Button(buttons, text="Cancel", command=dialog.destroy).pack(side="left", padx=5)
        dialog.bind("<Return>", lambda _e: accept())
        dialog.bind("<Escape>", lambda _e: dialog.destroy())

        self.root.update_idletasks()
        dialog.update_idletasks()
        width, height = dialog.winfo_reqwidth(), dialog.winfo_reqheight()
        parent_x, parent_y = self.root.winfo_rootx(), self.root.winfo_rooty()
        parent_width, parent_height = self.root.winfo_width(), self.root.winfo_height()
        screen_width, screen_height = self.root.winfo_screenwidth(), self.root.winfo_screenheight()
        x = max(0, min(screen_width - width, parent_x + (parent_width - width) // 2))
        y = max(0, min(screen_height - height, parent_y + (parent_height - height) // 2))
        dialog.geometry(f"{width}x{height}+{x}+{y}")
        dialog.deiconify()
        dialog.grab_set()
        dialog.focus_set()
        dialog.wait_window()
        return result[0]

    @staticmethod
    def _sync_legacy_bonus_fields(node: dict) -> None:
        bonuses = node.get("bonuses") or []
        if bonuses:
            node["bonus"] = bonuses[0].get("bonus", "")
            node["perRank"] = bonuses[0].get("perRank", 0)
            node["selectedBonusIndex"] = min(int(node.get("selectedBonusIndex", 0)), len(bonuses) - 1)

    def remove_link(self) -> None:
        node = self.get_node(self.primary)
        sel = self.link_table.selection()
        if not node or not sel:
            return
        try:
            edge_index = int(sel[0].replace("edge", ""))
        except ValueError:
            return
        if edge_index >= len(self.doc.get("edges", [])):
            return
        self.begin_change()
        self.doc["edges"].pop(edge_index)
        self.refresh_inspector()
        self.draw()
        self.set_status("Link removed.")

    def find_next(self) -> None:
        query = self.navigator_query_var.get().strip().casefold()
        if not query:
            return
        matches = [node for node in self.nodes()
                   if self._category_is_visible(str(node.get("category", "COMBAT"))) and
                   query in (str(node.get("name", "")) + " " + str(node.get("id", "")) + " " +
                             str(node.get("category", "")) + " " + str(node.get("type", ""))).casefold()]
        if not matches:
            self.set_status(f"No node found for '{query}'.")
            return
        current_idx = next((i for i, node in enumerate(matches) if str(node.get("id")) == self.primary), -1)
        node = matches[(current_idx + 1) % len(matches)]
        self.select(str(node.get("id")))
        cx, cy = center(node)
        self.pan_x = self.canvas.winfo_width() / 2 - cx * self.scale
        self.pan_y = self.canvas.winfo_height() / 2 - cy * self.scale
        self.draw()
        self.set_status(f"Match {current_idx + 2 if current_idx + 2 <= len(matches) else 1}/{len(matches)}: {node.get('name')}")

    def load_asset_zip(self) -> None:
        filename = filedialog.askopenfilename(title="Select Hytale Assets.zip",
            filetypes=[("Zip archives", "*.zip"), ("All files", "*.*")])
        if not filename:
            return
        try:
            archive = zipfile.ZipFile(filename)
            entries = {}
            for name in archive.namelist():
                normalized = name.replace("\\", "/")
                if normalized.casefold().endswith(".png"):
                    stem = Path(normalized).stem.casefold()
                    if stem.startswith("weapon_") or stem.startswith("armor_"):
                        entries.setdefault(stem, normalized)
            if self.asset_zip:
                self.asset_zip.close()
            self.asset_zip = archive
            self.zip_icon_entries = entries
            self.photo_cache.clear()
            self.file_photo_cache.clear()
            self.draw()
            self.set_status(f"Loaded {Path(filename).name}: indexed {len(entries)} item icons.")
        except (OSError, zipfile.BadZipFile) as exc:
            messagebox.showerror("Could not read asset pack", str(exc), parent=self.root)

    def set_status(self, message: str) -> None:
        if hasattr(self, "status_var"):
            self.status_var.set(message)

    def on_close(self) -> None:
        if self.ask_save_if_dirty():
            if self.asset_zip:
                self.asset_zip.close()
            self.root.destroy()


def main() -> None:
    import argparse
    parser = argparse.ArgumentParser(description="Edit a Forgified skill tree JSON interactively.")
    parser.add_argument("tree", nargs="?", type=Path, default=DEFAULT_TREE,
                        help="skill_tree_editor.json to open")
    args = parser.parse_args()
    root = tk.Tk()
    editor = SkillTreeEditor(root, args.tree)
    root.protocol("WM_DELETE_WINDOW", editor.on_close)
    root.mainloop()


if __name__ == "__main__":
    main()
