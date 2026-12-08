package beyond

private fun Palette.declarations(): String = variables.joinToString(" ") { (name, color) -> "--$name: $color;" }

/**
 * The one stylesheet every page shares. Colors come only from the palette's custom properties: light by default,
 * dark when the system prefers it, and `data-theme` on `<html>` (from the theme cookie) overrides the system.
 */
val STYLESHEET: String = """
:root { color-scheme: light; ${LIGHT_PALETTE.declarations()} }
@media (prefers-color-scheme: dark) {
  :root:not([data-theme=light]) { color-scheme: dark; ${DARK_PALETTE.declarations()} }
}
:root[data-theme=dark] { color-scheme: dark; ${DARK_PALETTE.declarations()} }

*, *::before, *::after { box-sizing: border-box; }
body { margin: 0; font-family: system-ui, -apple-system, "Segoe UI", sans-serif; line-height: 1.5;
  background: var(--bg); color: var(--text); overflow-wrap: anywhere; }
a { color: var(--link); text-underline-offset: .15em; }
:focus-visible { outline: 3px solid var(--focus); outline-offset: 2px; }
h1 { font-size: 1.75rem; line-height: 1.2; margin: .75rem 0 1rem; }
h2 { font-size: 1.3rem; margin: 1.75rem 0 .5rem; }
h3 { font-size: 1.05rem; margin: 1.25rem 0 .5rem; }
.visually-hidden { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }

.site-header { background: var(--surface); border-bottom: 1px solid var(--border); }
.bar, main, .site-footer { max-width: 52rem; margin: 0 auto; padding-inline: 1rem; }
.bar { display: flex; flex-wrap: wrap; align-items: center; gap: .5rem 1.5rem; padding-block: .6rem; }
.brand { font-weight: 700; color: var(--text); text-decoration: none; }
.site-header nav { display: flex; flex-wrap: wrap; align-items: center; gap: .25rem 1rem; }
.site-header nav ul { display: flex; flex-wrap: wrap; gap: .25rem 1rem; list-style: none; margin: 0; padding: 0; }
.nav-profile { color: var(--muted); }
.site-header nav a[aria-current=page] { color: var(--text); font-weight: 600; text-decoration-thickness: 2px; }
main { padding-block: .5rem 2rem; }
.site-footer { border-top: 1px solid var(--border); padding-block: 1rem 2rem; }

input, select, textarea, button { font: inherit; color: var(--text); background: var(--bg);
  border: 1px solid var(--control-border); border-radius: 6px; padding: .4rem .6rem; max-width: 100%; }
::placeholder { color: var(--muted); opacity: 1; }
input[type=number] { width: 6rem; }
input[type=checkbox] { width: 1.25rem; height: 1.25rem; accent-color: var(--primary); }
textarea { display: block; width: 100%; resize: vertical; }
button { background: var(--surface); cursor: pointer; }
button:hover { border-color: var(--text); }
button.primary { background: var(--primary); color: var(--on-primary); border-color: var(--primary); font-weight: 600; }
button.primary:hover { border-color: var(--text); }
button:disabled { cursor: progress; }
form { margin: .5rem 0; }
form.inline { display: inline; margin: 0; }
.field { display: flex; flex-direction: column; gap: .2rem; min-width: 0; max-width: 100%; margin-bottom: .5rem; }
.field-label { font-weight: 600; font-size: .9rem; }
.form-row { display: flex; flex-wrap: wrap; align-items: flex-end; gap: .5rem .75rem; }
.form-row .field { margin-bottom: 0; }
.form-row .field.grow { flex: 1 1 16rem; }
.field.grow input { width: 100%; }
.actions { display: flex; flex-wrap: wrap; gap: .5rem; }
.hint, .empty { color: var(--muted); }
.empty a { font-weight: 600; }

table { border-collapse: collapse; width: 100%; margin-bottom: 1rem; }
th, td { text-align: left; padding: .4rem .5rem; border-bottom: 1px solid var(--border); vertical-align: middle; }
th { color: var(--muted); font-size: .9rem; font-weight: 600; }
td.row-actions { white-space: nowrap; }
td.row-actions > * + * { margin-left: .35rem; }

.notice, .error, .reached { padding: .5rem .75rem; border-radius: 6px; border: 1px solid; border-left-width: 4px; }
.notice { background: var(--notice-bg); border-color: var(--notice-border); }
.error { background: var(--error-bg); color: var(--error-text); border-color: var(--error-border); }
.reached { background: var(--success-bg); border-color: var(--success-border); }
.badge, .kind { display: inline-block; font-size: .8rem; padding: .05rem .5rem; border-radius: 999px; white-space: nowrap; }
.badge { background: var(--badge-bg); color: var(--badge-text); font-weight: 600; }
.badge.done { background: var(--muted); color: var(--bg); }
.kind { background: var(--kind-bg); color: var(--kind-text); font-weight: normal; }
.goal, .summary { border: 1px solid var(--border); border-radius: 8px; padding: .25rem 1rem; margin-bottom: 1rem; }
.summary h2 { margin-top: .75rem; }
.evidence-review { border-left: 3px solid var(--control-border); padding-left: .75rem; margin: .75rem 0; }

.progress { margin: 1rem 0; }
.progress label { display: block; margin-bottom: .3rem; }
progress { appearance: none; -webkit-appearance: none; display: block; width: 100%; height: .8rem;
  border: 1px solid var(--control-border); border-radius: 999px; background: var(--bg); overflow: hidden; }
progress::-webkit-progress-bar { background: var(--bg); }
progress::-webkit-progress-value { background: var(--primary); }
progress::-moz-progress-bar { background: var(--primary); }
.path { padding-left: 1.75rem; }
.path > li { padding: .6rem .75rem; margin-bottom: .6rem; border: 1px solid var(--border); border-radius: 8px; }
.path > li.next { background: var(--success-bg); border: 2px solid var(--success-border); border-left-width: 6px; }
.path > li.done { color: var(--muted); border-style: dashed; }
.path > li.done strong { color: var(--muted); }
.step-head { display: flex; flex-wrap: wrap; align-items: center; gap: .25rem .5rem; }
.step-links { margin: .25rem 0; }

.theme-toggle { display: flex; flex-wrap: wrap; align-items: center; gap: .5rem; }
.segmented { display: inline-flex; flex-wrap: wrap; gap: .25rem; }
.segmented button[aria-pressed=true] { background: var(--primary); color: var(--on-primary); border-color: var(--primary); font-weight: 600; }

@media (max-width: 40rem) {
  h1 { font-size: 1.5rem; }
  table.stack thead { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); }
  table.stack, table.stack tbody, table.stack tr, table.stack td { display: block; width: 100%; }
  table.stack tr { border: 1px solid var(--border); border-radius: 8px; padding: .25rem .75rem; margin-bottom: .5rem; }
  table.stack td { display: flex; justify-content: space-between; align-items: center; gap: .75rem; border: 0; padding: .3rem 0; }
  table.stack td[data-label]::before { content: attr(data-label); color: var(--muted); font-weight: 600; font-size: .9rem; }
  table.stack td.row-actions { justify-content: flex-start; white-space: normal; }
  .path { padding-left: 1.25rem; }
}
""".trimStart()
