package beyond

private fun Palette.declarations(): String = variables.joinToString(" ") { (name, color) -> "--$name: $color;" }

/** Shared component styles. The theme cookie overrides the user's system color preference. */
val STYLESHEET: String = """
:root { color-scheme: light; ${LIGHT_PALETTE.declarations()} --radius: .625rem; }
@media (prefers-color-scheme: dark) {
  :root:not([data-theme=light]) { color-scheme: dark; ${DARK_PALETTE.declarations()} }
}
:root[data-theme=dark] { color-scheme: dark; ${DARK_PALETTE.declarations()} }

*, *::before, *::after { box-sizing: border-box; }
body { margin: 0; min-height: 100vh; display: flex; flex-direction: column;
  font: .9375rem/1.55 system-ui, -apple-system, "Segoe UI", sans-serif;
  background: var(--bg); color: var(--text); overflow-wrap: anywhere; }
a { color: var(--link); text-underline-offset: .2em; }
a:hover { text-decoration-thickness: 2px; }
:focus-visible { outline: 2px solid var(--focus); outline-offset: 3px; }
h1, h2, h3 { line-height: 1.2; margin: 0; letter-spacing: -.025em; }
h1 { font-size: clamp(2rem, 5vw, 3rem); letter-spacing: -.045em; }
h2 { font-size: 1.25rem; }
h3 { font-size: 1.05rem; }
p { margin: .5rem 0 0; }
.visually-hidden, .skip-link:not(:focus) {
  position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap;
}
.skip-link:focus { position: absolute; z-index: 1; inset: .5rem auto auto .5rem; padding: .5rem 1rem; background: var(--card); }

.site-header { background: var(--card); border-bottom: 1px solid var(--border); }
.bar, main, .site-footer { width: min(100%, 70rem); margin-inline: auto; padding-inline: clamp(1rem, 4vw, 2rem); }
.bar { min-height: 4.25rem; display: flex; flex-wrap: wrap; align-items: center; gap: .75rem 1.5rem; padding-block: .75rem; }
.brand { display: inline-flex; align-items: center; gap: .65rem; font-weight: 720; color: var(--text); text-decoration: none; }
.brand-mark { display: grid; place-items: center; width: 2rem; height: 2rem; background: var(--primary);
  color: var(--on-primary); border-radius: var(--radius); font-size: 1.25rem; }
.site-header nav { display: flex; flex: 1; flex-wrap: wrap; align-items: center; gap: .5rem 1rem; }
.site-header nav ul { display: flex; flex-wrap: wrap; gap: .2rem; list-style: none; margin: 0; padding: 0; }
.site-header nav a { display: block; padding: .45rem .7rem; border-radius: var(--radius); color: var(--muted);
  font-size: .875rem; font-weight: 550; text-decoration: none; }
.site-header nav a:hover, .site-header nav a[aria-current=page] { background: var(--surface); color: var(--text); }
.site-header nav a[aria-current=page] { box-shadow: inset 0 -2px var(--primary); }
.nav-profile { color: var(--muted); font-size: .875rem; padding-inline-start: 1rem; border-inline-start: 1px solid var(--border); }
.switch-profile { margin-inline-start: auto; }
main { flex: 1; padding-block: clamp(2rem, 5vw, 3.5rem) 4rem; }
.site-footer { padding-block: 1rem 1.5rem; border-top: 1px solid var(--border); }
.page-heading { margin-bottom: 1.75rem; }
.page-heading p { max-width: 62ch; color: var(--muted); margin-top: .65rem; }
.page-heading p:first-child { margin: 0 0 .75rem; }
.home-heading { padding-block: clamp(.5rem, 3vw, 2rem); }
.home-heading h1 { font-size: clamp(2rem, 6vw, 3.75rem); }
.home-heading p { font-size: 1.05rem; }

.card, .path > li {
  --padding: clamp(1rem, 2.5vw, 1.5rem);
  min-width: 0; padding: var(--padding); border: 1px solid var(--border);
  border-radius: calc(var(--radius) + .25rem); background: var(--card);
  box-shadow: 0 1px 2px color-mix(in srgb, var(--text) 6%, transparent);
}
main > * + .card, main > .card + *, main > h2 + * { margin-top: 1rem; }
main > * + h2 { margin-top: 1.5rem; }
.card > h3:not(:first-child) { margin-top: 1.35rem; }
.workspace-grid, .catalog-grid { display: grid; gap: 1rem; }
.workspace-grid { grid-template-columns: minmax(0, 3fr) minmax(0, 2fr); align-items: start; }
.catalog-grid { grid-template-columns: repeat(auto-fit, minmax(min(100%, 25rem), 1fr)); }
.create-profile form { margin-top: 1rem; }
.profile-list, .requirements { list-style: none; margin: 1rem 0 0; padding: 0; }
.profile-list li + li { margin-top: .5rem; }
.profile-list a { display: flex; align-items: center; gap: .75rem; padding: .65rem;
  border: 1px solid var(--border); border-radius: var(--radius); color: var(--text); text-decoration: none; }
.profile-list a:hover { background: var(--surface); border-color: var(--control-border); }
.avatar { flex: 0 0 2.25rem; height: 2.25rem; display: grid; place-items: center; border-radius: 50%;
  background: var(--kind-bg); color: var(--kind-text); font-size: .8125rem; font-weight: 700; }
.profile-name { font-weight: 600; min-width: 0; }
.arrow { margin-inline-start: auto; padding-inline: .25rem; color: var(--muted); }
.catalog-card { display: flex; flex-direction: column; align-items: flex-start; }
.catalog-card > form { margin: auto 0 0; padding-top: 1rem; }
.current-goal { border-color: var(--success-border); }
.requirements { width: 100%; }
.requirements li { display: flex; align-items: baseline; justify-content: space-between; gap: .5rem 1rem; padding: .45rem 0; }
.requirements li + li { border-top: 1px solid var(--border); }
.requirement-level { color: var(--muted); font-size: .875rem; text-align: end; }

input, select, textarea, button, .button { font: inherit; color: var(--text);
  border: 1px solid var(--control-border); border-radius: var(--radius); max-width: 100%; }
input, select, textarea { background: var(--card); padding: .45rem .7rem; min-height: 2.5rem; }
select:not([multiple]) { appearance: none; -webkit-appearance: none; padding-right: 2.25rem;
  background-image: linear-gradient(45deg, transparent 50%, var(--muted) 50%),
    linear-gradient(135deg, var(--muted) 50%, transparent 50%);
  background-position: calc(100% - 1.15rem) 55%, calc(100% - .85rem) 55%;
  background-size: .3rem .3rem; background-repeat: no-repeat; }
::placeholder { color: var(--muted); opacity: 1; }
input[type=number] { width: 6rem; }
input[type=checkbox] { width: 1.125rem; height: 1.125rem; min-height: 0; accent-color: var(--primary); }
textarea { display: block; width: 100%; min-height: 4.5rem; resize: vertical; }
button, .button { display: inline-flex; align-items: center; justify-content: center; min-height: 2.5rem;
  padding: .4rem .8rem; background: var(--card); font-size: .875rem; font-weight: 600; cursor: pointer; text-decoration: none; }
button:hover, .button:hover { background: var(--surface); border-color: var(--text); }
.primary { background: var(--primary); color: var(--on-primary); border-color: var(--primary); }
button.primary:hover, .button.primary:hover { background: color-mix(in srgb, var(--primary) 88%, var(--bg)); border-color: var(--primary); }
button.destructive:hover { color: var(--error-text); background: var(--error-bg); border-color: var(--error-border); }
button:disabled, a[data-busy] { cursor: progress; }
form { margin: .75rem 0 0; }
form.inline { display: inline; margin: 0; }
.field { display: flex; flex-direction: column; gap: .35rem; min-width: 0; max-width: 100%; margin-bottom: .75rem; }
.field-label { font-weight: 600; font-size: .875rem; }
.form-row { display: flex; flex-wrap: wrap; align-items: flex-end; gap: .75rem; }
.form-row .field { margin-bottom: 0; }
.form-row .field.grow { flex: 1 1 16rem; }
.field.grow input, .field.grow select { width: 100%; }
.actions, .goal-heading { display: flex; flex-wrap: wrap; align-items: center; gap: .5rem; }
.goal-heading { margin: .75rem 0; }
.hint, .empty, .step-level { color: var(--muted); }
.empty { padding: .875rem; margin-top: .75rem; border: 1px dashed var(--border); border-radius: var(--radius); }
.empty a { font-weight: 600; }

table { border-collapse: collapse; width: 100%; margin-block: .75rem 1rem; }
th, td { text-align: start; padding: .65rem .5rem; border-bottom: 1px solid var(--border); vertical-align: middle; }
th { color: var(--muted); background: var(--surface); font-size: .8125rem; font-weight: 600; }
td.row-actions { text-align: end; white-space: nowrap; }
td.row-actions > * + * { margin-inline-start: .35rem; }

.notice, .error, .reached { padding: .8rem 1rem; margin: 0 0 1rem; border-radius: var(--radius); border: 1px solid; }
.notice { background: var(--notice-bg); border-color: var(--notice-border); }
.error { background: var(--error-bg); color: var(--error-text); border-color: var(--error-border); }
.reached { background: var(--success-bg); border-color: var(--success-border); }
.badge, .kind { display: inline-flex; align-items: center; font-size: .75rem; padding: .15rem .55rem;
  border-radius: 999px; font-weight: 600; }
.badge { background: var(--badge-bg); color: var(--badge-text); }
.badge.done { background: var(--surface); color: var(--muted); }
.kind { background: var(--kind-bg); color: var(--kind-text); }
.evidence-review { border-inline-start: 3px solid var(--control-border); padding-inline-start: .75rem; margin-top: 1rem; }

.progress label, .step-head { display: flex; flex-wrap: wrap; justify-content: space-between; align-items: center; gap: .25rem .75rem; }
.progress label { margin-bottom: .5rem; }
progress { appearance: none; -webkit-appearance: none; display: block; width: 100%; height: .65rem;
  border: 1px solid var(--control-border); border-radius: 999px; background: var(--surface); overflow: hidden; }
progress::-webkit-progress-bar { background: var(--surface); }
progress::-webkit-progress-value { background: var(--primary); }
progress::-moz-progress-bar { background: var(--primary); }
.progress p { margin-top: .85rem; }
form[data-pending].form-row > .hint { margin-block: auto; }
.path, .plan { padding-inline-start: 1.6rem; }
.path > li + li, .plan > li + li { margin-top: .75rem; }
.path > li::marker, .plan > li::marker { color: var(--muted); font-weight: 600; font-variant-numeric: tabular-nums; }
.path > li.next { background: var(--success-bg); border-color: var(--success-border); }
.path > li:target { outline: 2px solid var(--focus); outline-offset: 2px; }
.step-level { font-size: .875rem; }
.step-links { margin-block: .75rem; }
.evidence-form { padding-top: .875rem; border-top: 1px solid var(--border); }

.theme-toggle { display: flex; flex-wrap: wrap; align-items: center; gap: .65rem; margin: 0; }
.segmented { display: inline-flex; flex-wrap: wrap; gap: .15rem; padding: .2rem;
  background: var(--surface); border-radius: var(--radius); }
.segmented button { border-color: transparent; background: transparent; color: var(--muted); min-height: 2rem; padding: .25rem .6rem; }
.segmented button:hover, .segmented button[aria-pressed=true] { border-color: var(--border); background: var(--card); color: var(--text); }

@media (max-width: 42rem) {
  .workspace-grid { grid-template-columns: minmax(0, 1fr); }
  .site-header nav { flex-basis: 100%; }
  .nav-profile { flex-basis: 100%; padding-inline-start: 0; border: 0; }
  .switch-profile { margin-inline-start: 0; }
  table.stack thead { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); }
  table.stack, table.stack tbody, table.stack tr, table.stack td { display: block; width: 100%; }
  table.stack tr { border: 1px solid var(--border); border-radius: var(--radius); padding: .35rem .75rem; margin-bottom: .5rem; }
  table.stack td { display: flex; justify-content: space-between; align-items: center; gap: .5rem;
    border: 0; padding: .3rem 0; }
  table.stack td > * { min-width: 0; }
  table.stack td[data-label]::before { content: attr(data-label); color: var(--muted); font-size: .8125rem; font-weight: 600; }
  table.stack td.row-actions { justify-content: flex-start; flex-wrap: wrap; white-space: normal; }
  table.stack td.row-actions > * + * { margin-inline-start: 0; }
  table.stack td.row-actions:empty { display: none; }
  .path, .plan { padding-inline-start: 1.25rem; }
}
""".trimStart()
