"""MkDocs hooks for the Cambium docs site.

The docs are written to read on GitHub: pages link each other relatively, and link out of docs/ to source files,
module READMEs and the top-level README/CHANGELOG/CONTRIBUTING/RELEASING. This hook makes the same files a site
without changing them:

* on_files adds the top-level files as generated pages (README.md becomes the home page), and every module's
  README.md as a page under modules/, so there is one copy of each, not a site copy that drifts. A module README is
  found by walking the repository, so a new one must be added to the nav, or the strict build fails.
* on_page_markdown rewrites each relative link by the repository path it points at: into docs/ (or to a generated
  page) it becomes a site-relative link, which MkDocs then validates; anywhere else in the repository it becomes a
  GitHub link. A link to a path that does not exist is left as it is, so the strict build reports it.
  MkDocs does not touch raw HTML (<img src=...>), so a site link there is resolved here, against the page's URL,
  and checked here: a missing target is a warning, which fails the strict build.
"""

import logging
import os
import posixpath
import re
from urllib.parse import unquote

from mkdocs.structure.files import File

log = logging.getLogger("mkdocs.hooks.cambium")

REPO_URL = "https://github.com/sdybiec/Cambium"
BRANCH = "main"

# Site page -> repository file it is generated from. Module READMEs are added to these by on_files.
TOP_LEVEL = {
    "index.md": "README.md",
    "project/changelog.md": "CHANGELOG.md",
    "project/contributing.md": "CONTRIBUTING.md",
    "project/releasing.md": "RELEASING.md",
}
GENERATED = dict(TOP_LEVEL)
_GENERATED_BY_REPO_PATH = {}

# Directories that hold no module README: the docs themselves, build output, and tool state.
_SKIP_DIRS = {"docs", "site", "target", "bin", "node_modules", "tools"}

# Markdown links/images: [text](target) or ![alt](target "title"), and HTML src/href attributes.
_MD_LINK = re.compile(r'(\]\()(<?)([^)\s>]+)(>?)((?:\s+"[^"]*")?\))')
_HTML_ATTR = re.compile(r'(\b(?:src|href)=")([^"]+)(")')
_FENCE = re.compile(r'^\s*(```|~~~)')


def _repo_root(config):
    return os.path.dirname(os.path.abspath(config.config_file_path))


def _module_readmes(root):
    """Repository path of each module's README.md: any directory below the root but outside _SKIP_DIRS."""
    found = []
    for dirpath, dirnames, filenames in os.walk(root):
        dirnames[:] = sorted(d for d in dirnames if not d.startswith(".") and d not in _SKIP_DIRS)
        if dirpath != root and "README.md" in filenames:
            found.append(posixpath.join(os.path.relpath(dirpath, root).replace(os.sep, "/"), "README.md"))
    return found


def on_files(files, config):
    root = _repo_root(config)
    GENERATED.clear()
    GENERATED.update(TOP_LEVEL)
    for repo_path in _module_readmes(root):
        GENERATED["modules/" + posixpath.dirname(repo_path) + ".md"] = repo_path
    _GENERATED_BY_REPO_PATH.clear()
    _GENERATED_BY_REPO_PATH.update({repo: site for site, repo in GENERATED.items()})
    for site_path, repo_path in GENERATED.items():
        with open(os.path.join(root, repo_path), encoding="utf-8") as f:
            files.append(File.generated(config, site_path, content=f.read()))
    return files


def _is_bare_dir(root, repo_path):
    """A directory with no index page: GitHub shows it as a file listing, the site has nothing to show."""
    full = os.path.join(root, repo_path)
    return os.path.isdir(full) and not any(
        os.path.isfile(os.path.join(full, name)) for name in ("index.md", "README.md"))


def _rewrite(target, page_repo_path, page_site_path, root, html_page=None, files=None):
    if re.match(r'^[a-zA-Z][a-zA-Z0-9+.-]*:', target) or target.startswith(("#", "/")):
        return target  # absolute URL, mailto:, in-page anchor, or site-absolute: not ours to touch
    path, sep, fragment = target.partition("#")
    if not path:
        return target
    repo_target = posixpath.normpath(posixpath.join(posixpath.dirname(page_repo_path), unquote(path)))
    suffix = sep + fragment

    if repo_target in _GENERATED_BY_REPO_PATH:
        site_target = _GENERATED_BY_REPO_PATH[repo_target]
    elif posixpath.join(repo_target, "README.md") in _GENERATED_BY_REPO_PATH:
        site_target = _GENERATED_BY_REPO_PATH[posixpath.join(repo_target, "README.md")]  # a module directory
    elif (repo_target == "docs" or repo_target.startswith("docs/")) and not _is_bare_dir(root, repo_target):
        site_target = repo_target[len("docs/"):] or "."
    else:
        full = os.path.join(root, repo_target)
        if not os.path.exists(full):
            return target  # broken in the repository too: leave it for the strict build to report
        kind = "tree" if os.path.isdir(full) else "blob"
        return f"{REPO_URL}/{kind}/{BRANCH}/{repo_target}{suffix}"

    if html_page is not None:
        return _html_url(site_target, html_page, files, target) + suffix

    rel = posixpath.relpath(site_target, posixpath.dirname(page_site_path) or ".")
    if path.endswith("/") and not rel.endswith("/") and not site_target.endswith(".md"):
        rel += "/"
    return rel + suffix


def _html_url(site_target, page, files, original):
    """URL of site_target relative to page's URL: what a browser resolves raw HTML against."""
    site_target = posixpath.normpath(site_target)
    file = files.get_file_from_path(site_target) or files.get_file_from_path(posixpath.join(site_target, "index.md"))
    if file is None:
        log.warning("Doc file '%s' contains an HTML link '%s' to '%s', which is not in the site.",
                    page.file.src_uri, original, site_target)
        return original
    # A browser resolves against the page URL's directory: "GOLDEN-PATHS/" is one, the home page "" is the root.
    base = page.url if page.url.endswith("/") else posixpath.dirname(page.url)
    rel = posixpath.relpath(file.url.rstrip("/") or ".", base.rstrip("/") or ".")
    return rel + "/" if file.url.endswith("/") or not file.url else rel


def on_page_markdown(markdown, page, config, files):
    root = _repo_root(config)
    site_path = page.file.src_uri
    repo_path = GENERATED.get(site_path, "docs/" + site_path)
    if site_path in GENERATED:
        page.edit_url = f"{REPO_URL}/edit/{BRANCH}/{repo_path}"  # edit_uri points into docs/, where these are not

    out, in_fence = [], False
    for line in markdown.split("\n"):
        if _FENCE.match(line):
            in_fence = not in_fence
        if not in_fence:
            line = _MD_LINK.sub(lambda m: m.group(1) + m.group(2)
                                + _rewrite(m.group(3), repo_path, site_path, root) + m.group(4) + m.group(5), line)
            line = _HTML_ATTR.sub(lambda m: m.group(1) + _rewrite(m.group(2), repo_path, site_path, root, page, files)
                                  + m.group(3), line)
        out.append(line)
    return "\n".join(out)
