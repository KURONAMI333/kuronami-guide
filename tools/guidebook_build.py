#!/usr/bin/env python3
"""Convert one guidebook Markdown manuscript into KQT game data and a static web page."""

import argparse
import html
import json
import re
from pathlib import Path

FRONTMATTER = re.compile(r"\A---\s*\n(.*?)\n---\s*(?:\n|\Z)", re.S)
SECTION = re.compile(r"^##\s+([a-z0-9_]+)\s*:\s*(.+?)\s*$")
RECIPE = re.compile(r"!recipe\[([^\]]+)\]")
LINK = re.compile(r"\[\[([^\]|]+?)(?:\|([^\]]+?))?\]\]")
ITEM = re.compile(r"\{item:([^}\s]+)(?:\s+\d+)?\}")
COLOR = re.compile(r"&[0-9a-fklmnor]")
WEB_TOKEN = re.compile(
    r"!recipe\[(?P<recipe>[^\]]+)\]"
    r"|\{embed:(?P<embed>[^}]+)\}"
    r"|\{item:(?P<item>[^}\s]+)(?:\s+\d+)?\}"
    r"|\[\[(?P<target>[^\]|]+?)(?:\|(?P<label>[^\]]+?))?\]\]"
)

ID_PATTERN = re.compile(r"[a-z0-9_.-]+")

ITEM_NAMES = {
    "minecraft:raw_iron": "生鉄",
    "minecraft:iron_ingot": "鉄インゴット",
    "minecraft:iron_ingot_from_smelting_raw_iron": "鉄インゴット（精錬）",
    "minecraft:iron_pickaxe": "鉄のつるはし",
    "minecraft:iron_sword": "鉄の剣",
    "minecraft:stick": "棒",
    "minecraft:oak_planks": "オークの板材",
    "minecraft:cobblestone": "丸石",
    "minecraft:stone_pickaxe": "石のつるはし",
    "minecraft:furnace": "かまど",
    "minecraft:bread": "パン",
    "minecraft:wheat": "小麦",
    "minecraft:coal": "石炭",
    "minecraft:charcoal": "木炭",
    "minecraft:oak_log": "オークの原木",
}

RECIPES = {
    "minecraft:iron_ingot_from_smelting_raw_iron": {
        "kind": "cooking", "grid": [["minecraft:raw_iron"]], "result": "minecraft:iron_ingot"},
    "minecraft:iron_pickaxe": {
        "kind": "crafting",
        "grid": [
            ["minecraft:iron_ingot", "minecraft:iron_ingot", "minecraft:iron_ingot"],
            ["", "minecraft:stick", ""],
            ["", "minecraft:stick", ""],
        ],
        "result": "minecraft:iron_pickaxe",
    },
    "minecraft:stone_pickaxe": {
        "kind": "crafting",
        "grid": [
            ["minecraft:cobblestone", "minecraft:cobblestone", "minecraft:cobblestone"],
            ["", "minecraft:stick", ""],
            ["", "minecraft:stick", ""],
        ],
        "result": "minecraft:stone_pickaxe",
    },
    "minecraft:furnace": {
        "kind": "crafting",
        "grid": [
            ["minecraft:cobblestone", "minecraft:cobblestone", "minecraft:cobblestone"],
            ["minecraft:cobblestone", "", "minecraft:cobblestone"],
            ["minecraft:cobblestone", "minecraft:cobblestone", "minecraft:cobblestone"],
        ],
        "result": "minecraft:furnace",
    },
    "minecraft:bread": {"kind": "crafting", "grid": [["minecraft:wheat"] * 3], "result": "minecraft:bread"},
}


def validate_id(value: str, label: str) -> str:
    if not value or not ID_PATTERN.fullmatch(value) or ".." in value:
        raise ValueError(f"{label} must be a lower-case id of [a-z0-9_.-] without '..': {value!r}")
    if value.startswith(".") or value.endswith("."):
        raise ValueError(f"{label} must not start or end with a dot: {value!r}")
    return value


def item_name(item_id: str) -> str:
    return ITEM_NAMES.get(item_id, item_id.rsplit(":", 1)[-1].replace("_", " "))


def parse(source: str) -> dict:
    text = source.replace("\r\n", "\n")
    meta = {}
    body = text
    match = FRONTMATTER.match(text)
    if match:
        for line in match.group(1).splitlines():
            if ":" in line:
                key, value = line.split(":", 1)
                meta[key.strip()] = value.strip()
        body = text[match.end():]

    for key in ("namespace", "chapter", "locale"):
        validate_id(meta.get(key, ""), f"frontmatter '{key}'")

    chapter_title = meta.get("title", "")
    intro = []
    sections = []
    seen = set()
    current = None
    for raw in body.splitlines():
        line = raw.rstrip()
        heading = line.strip()
        if heading.startswith("# "):
            chapter_title = heading[2:].strip()
            continue
        section = SECTION.match(line)
        if section:
            node = validate_id(section.group(1), "section id")
            if node in seen:
                raise ValueError(f"duplicate section id: {node}")
            seen.add(node)
            current = {"id": node, "title": section.group(2), "lines": []}
            sections.append(current)
            continue
        if heading.startswith("##"):
            raise ValueError(f"a section must be '## id: Title': {line}")
        if current is None:
            intro.append(line)
        elif line or (current["lines"] and current["lines"][-1]):
            current["lines"].append(line)

    intro = trimmed(intro)
    for section in sections:
        section["lines"] = trimmed(section["lines"])
    if not chapter_title:
        raise ValueError("the chapter needs a title (frontmatter title or a '# ' heading)")
    if not sections:
        raise ValueError("the manuscript needs at least one '## id: Title' section")
    return {"meta": meta, "title": chapter_title, "intro": intro, "sections": sections}


def trimmed(lines: list) -> list:
    """Blank lines kept only between paragraphs: none at either end, never two in a row."""
    out = []
    for line in lines:
        if line or (out and out[-1]):
            out.append(line)
    while out and not out[-1]:
        out.pop()
    return out


def markup_line(line: str) -> str:
    line = RECIPE.sub(lambda m: "{embed:" + m.group(1).strip() + "}", line)
    return LINK.sub(lambda m: "{quest:" + m.group(1).strip() + " " + (m.group(2) or m.group(1)).strip() + "}", line)


def description(section: dict) -> str:
    return "\n".join(markup_line(line) for line in section["lines"])


def game_data(parsed: dict):
    meta = parsed["meta"]
    ns = meta["namespace"]
    chapter = meta["chapter"]
    nodes = {}
    lang = {f"progression.{ns}.{chapter}.title": parsed["title"]}
    for index, section in enumerate(parsed["sections"]):
        node = section["id"]
        nodes[node] = {"x": index * 3, "y": 0, "tasks": [], "rewards": []}
        lang[f"progression.{ns}.{chapter}.{node}.title"] = section["title"]
        text = description(section)
        if index == 0 and parsed["intro"]:
            # A chapter has no text of its own in game, so the lead-in opens the first page.
            lead = "\n".join(markup_line(line) for line in parsed["intro"])
            text = lead + ("\n\n" + text if text else "")
        lang[f"progression.{ns}.{chapter}.{node}.desc"] = text
    chapter_json = {
        "icon": {"id": "minecraft:book"},
        "order": 0,
        "layout": "free",
        "decorations": [],
        "defaults": {"shape": "square", "size": 1},
        "nodes": nodes,
    }
    return chapter_json, lang


def item_html(item_id: str) -> str:
    short = item_id.rsplit(":", 1)[-1]
    return ('<span class="item-inline"><span class="item-name">' + html.escape(item_name(item_id))
            + '</span><code class="item-id">' + html.escape(short) + '</code></span>')


def stack_html(item_id: str) -> str:
    short = item_id.rsplit(":", 1)[-1]
    return ('<span class="item-name">' + html.escape(item_name(item_id))
            + '</span><code class="item-id">' + html.escape(short) + '</code>')


def recipe_html(recipe_id: str) -> str:
    recipe = RECIPES.get(recipe_id)
    parts = ['<div class="recipe">']
    parts.append('<div class="recipe-title">' + html.escape(item_name(recipe_id))
                 + ' <code>' + html.escape(recipe_id) + '</code></div>')
    if recipe is None:
        parts.append('<div class="recipe-body">'
                     + item_html(recipe_id)
                     + '<span class="arrow">?</span>'
                     + '<div class="recipe-note">レシピの材料はこの原稿に収録されていません</div></div>')
        parts.append('</div>')
        return "".join(parts)
    grid = recipe["grid"]
    parts.append('<div class="recipe-body"><div class="recipe-grid">')
    for row in grid:
        parts.append('<div class="recipe-row">')
        for cell_id in row:
            if cell_id:
                parts.append('<div class="recipe-cell">' + stack_html(cell_id) + '</div>')
            else:
                parts.append('<div class="recipe-cell empty"></div>')
        parts.append('</div>')
    parts.append('</div>')
    parts.append('<span class="arrow">' + ('&#8595;' if recipe["kind"] == "cooking" else '&#8594;') + '</span>')
    parts.append('<div class="recipe-result">' + stack_html(recipe["result"]) + '</div>')
    parts.append('</div></div>')
    return "".join(parts)


def web_line(line: str) -> str:
    out = []
    pos = 0
    for m in WEB_TOKEN.finditer(line):
        out.append(html.escape(COLOR.sub("", line[pos:m.start()]), quote=False))
        if m.group("recipe") or m.group("embed"):
            out.append(recipe_html((m.group("recipe") or m.group("embed")).strip()))
        elif m.group("item"):
            out.append(item_html(m.group("item")))
        else:
            target = m.group("target").strip()
            label = (m.group("label") or target).strip()
            anchor = target.rsplit("/", 1)[-1]
            out.append(f'<a href="#{html.escape(anchor)}">{html.escape(label)}</a>')
        pos = m.end()
    out.append(html.escape(COLOR.sub("", line[pos:]), quote=False))
    return "".join(out)


def web_page(parsed: dict) -> str:
    locale = parsed["meta"]["locale"]
    parts = [
        "<!DOCTYPE html>",
        '<html lang="' + html.escape(locale.replace("_", "-")) + '">',
        "<head>",
        '  <meta charset="utf-8">',
        '  <meta name="viewport" content="width=device-width, initial-scale=1">',
        "  <title>" + html.escape(parsed["title"]) + "</title>",
        "  <style>",
        "    body{max-width:46rem;margin:2rem auto;padding:0 1rem;font:16px/1.7 sans-serif}",
        "    h1{border-bottom:2px solid #888;padding-bottom:.4rem}",
        "    h2{margin-top:2rem}",
        "    code{font-family:monospace}",
        "    .item-inline{white-space:nowrap}",
        "    .item-id{font-size:.75em;color:#555;margin-left:.25em}",
        "    .recipe{border:1px solid #bbb;border-radius:6px;padding:.6rem;margin:.8rem 0;background:#f6f6f6;color:#222}",
        "    .recipe-title{font-weight:bold;margin-bottom:.4rem}",
        "    .recipe-body{display:flex;align-items:center;gap:.8rem;flex-wrap:wrap}",
        "    .recipe-grid{display:inline-block;border:2px solid #888;padding:2px;background:#e8e8e8}",
        "    .recipe-row{display:flex}",
        "    .recipe-cell{width:5rem;height:4rem;margin:2px;border:1px solid #999;background:#fff;"
        "display:flex;flex-direction:column;align-items:center;justify-content:center;text-align:center;"
        "font-size:.72rem;line-height:1.2;overflow:hidden;word-break:break-all}",
        "    .recipe-cell.empty{border-color:#ccc;background:#fafafa}",
        "    .recipe-result{padding:.4rem .6rem;border:2px solid #888;background:#fff}",
        "    .arrow{font-size:1.6rem;color:#555}",
        "    .recipe-note{font-size:.85rem;color:#666}",
        "  </style>",
        "</head>",
        "<body>",
        "  <h1>" + html.escape(parsed["title"]) + "</h1>",
    ]
    for line in parsed["intro"]:
        if line:
            parts.append("  <p>" + web_line(line) + "</p>")
    for section in parsed["sections"]:
        parts.append('  <h2 id="' + html.escape(section["id"]) + '">' + html.escape(section["title"]) + "</h2>")
        for line in section["lines"]:
            if not line:
                continue
            rendered = web_line(line)
            if RECIPE.fullmatch(line.strip()):
                parts.append("  " + rendered)
            else:
                parts.append("  <p>" + rendered + "</p>")
    parts.extend(["</body>", "</html>", ""])
    return "\n".join(parts)


def write_json(path: Path, value) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(value, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")


def merged_lang(path: Path, lang: dict, prefix: str) -> dict:
    """
    Chapters of one namespace and locale share a lang file. This chapter's keys (all under prefix) replace the ones a
    previous build wrote, so an edited or removed section leaves nothing stale; other chapters' keys are kept.
    """
    if not path.exists():
        return dict(lang)
    previous = json.loads(path.read_text(encoding="utf-8"))
    if not isinstance(previous, dict):
        raise ValueError(f"{path} is not a JSON object")
    merged = {key: value for key, value in previous.items() if not key.startswith(prefix)}
    merged.update(lang)
    return merged


def build(source: Path, out: Path) -> dict:
    parsed = parse(source.read_text(encoding="utf-8"))
    meta = parsed["meta"]
    game = out / "game" / "data" / meta["namespace"] / "kuronami_guide"
    chapter_json, lang = game_data(parsed)
    lang_path = game / "lang" / (meta["locale"] + ".json")
    # Read and merge before writing anything, so a bad lang file leaves every output as it was.
    merged = merged_lang(lang_path, lang, f"progression.{meta['namespace']}.{meta['chapter']}.")
    write_json(game / "chapters" / (meta["chapter"] + ".json"), chapter_json)
    write_json(lang_path, merged)
    page = out / "web" / (meta["namespace"] + "-" + meta["chapter"] + "-" + meta["locale"] + ".html")
    page.parent.mkdir(parents=True, exist_ok=True)
    page.write_text(web_page(parsed), encoding="utf-8")
    return {"chapter": game / "chapters" / (meta["chapter"] + ".json"),
            "lang": game / "lang" / (meta["locale"] + ".json"),
            "html": page}


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", required=True, type=Path, help="Markdown manuscript")
    parser.add_argument("--out", required=True, type=Path, help="Output directory")
    args = parser.parse_args()
    paths = build(args.source, args.out)
    print(f"chapter: {paths['chapter']}")
    print(f"lang:    {paths['lang']}")
    print(f"html:    {paths['html']}")


if __name__ == "__main__":
    main()
