# Flyway documentation — Claude Code Guide

`documentation/` is the Jekyll source for the public Flyway reference at documentation.red-gate.com. Its readers are Flyway users outside Redgate.

## Diátaxis

We are moving the docs to [Diátaxis](https://diataxis.fr/). Every page has exactly one purpose, so it serves one kind of reader need:

| Type            | Reader is...          | The page...                                     | Test                                                |
|-----------------|-----------------------|-------------------------------------------------|-----------------------------------------------------|
| **Tutorial**    | learning, by doing    | leads a newcomer through a lesson to a sure win | Could a beginner follow it start to finish safely?  |
| **How-to guide**| working, on a task    | gives the steps to reach a goal they already have | Does it start from "I want to..." and end there?  |
| **Reference**   | working, looking up   | describes the machinery, accurately and fully   | Would someone scan it rather than read it?          |
| **Explanation** | studying, to understand | discusses why, context, trade-offs, design    | Could you read it away from the keyboard?           |

Before writing or changing a page, decide which type it is. Write only that type's content and link to the other types for the rest.

Use `/diataxis` to classify a page or section, split a mixed page, or review docs changes.

## Section types

| Section                                | Type      |
|----------------------------------------|-----------|
| `Reference/Tutorials`                  | Tutorial  |
| `Reference/Database Driver Reference`  | Reference |
| `Reference/Configuration`              | Reference |
| `Reference/Commands`                   | Reference |
| `Reference/Command-line Parameters`    | Reference |
| `Reference/Environment Variables`      | Reference |
| `Reference/Script Configuration`       | Reference |
| `Reference/Exit codes and error codes` | Reference |
| `Reference/Callback Events`            | Reference |
| `Reference/Filter Formats`             | Reference |

Other sections are not classified yet. Decide the type of each page you touch from the tests above, and say in the PR which type you used. Don't move or restructure a section that isn't listed here.

## Rules for each type

### Tutorial

- Model: `Reference/Tutorials/Tutorial - Checking Permit Expiry.md`
- State what the reader will build and roughly how long it takes, then **Before you start** with the prerequisites
- Use numbered `## Step n:` headings. Each step gives a concrete action and the visible result to expect
- Take one path. Leave out alternatives, options and edge cases, and link to reference pages for them
- Keep explanation to a sentence and link to the explanation page for more
- End with **What you have done** and where to go next
- Every command must work as written in a fresh environment, such as the Docker containers the tutorial starts

### How-to guide

- Title it with the goal: "Run migrations behind a firewall", not "Firewalls"
- Assume the reader already knows Flyway. Don't teach basics
- Give only the steps for that goal. Mention a variation in one line where the reader has to choose
- Don't explain why or describe every option. Link to explanation and reference pages

### Reference

- Match the template of the section's sibling pages. For example, a setting page has **Description**, **Type**, **Default** and **Usage** (Flyway Desktop, Command-line, TOML, Environment Variable, API, Gradle, Maven)
- Be complete and neutral. State facts, defaults, limits, tier and supported versions
- Keep it to a short usage example per entry. Don't walk the reader through a task; link to a how-to guide or tutorial
- Don't put opinion, history or design rationale here; link to an explanation page

### Explanation

- Discuss one topic: why it works the way it does, the alternatives and the trade-offs
- Don't give steps or option tables; link to them

## Mixed pages

Many existing pages mix types: tutorials that are really how-to guides, reference pages with walkthroughs, FAQs that hold explanation.

- Don't add more of the wrong type to a mixed page
- When the task is to restructure a page, move the off-type content to a page of the right type and link to it
- Outside a restructuring task, keep the diff to the task and note the mix in the PR

## Keep content and URLs

- **Never drop content.** Information that belongs on another page moves there. Every fact, example, warning and caveat taken off a page must appear on its new page. If it has no home yet, leave it where it is and note it in the PR
- **Don't move, rename or retitle pages.** A page's URL on the published site comes from its path and its `subtitle:`, so changing either breaks links, and the redirects then have to be found and mapped by hand. Restructure by moving content between pages, extending existing pages, or adding new ones
- Only move or retitle a page when the user explicitly asks for it. Then list each old and new path in the PR description, update every link to it in `documentation/`, and add the old path to `redirect_from:` in the page's front matter

## Conventions

- Front matter: `subtitle:` is the page title. Pages that list child pages use `{% include childPages.html %}`
- Tier badges: `{% include teams.html %}`, `{% include enterprise.html %}`, `{% include redgate.html %}`, and so on, from `_includes/`
- Links between pages are relative: `[text](<Configuration/Flyway Namespace/Flyway Loggers Setting>)`
- CI runs Vale on `Reference/` with `_vale_config/_vale.ini`. Add product and database terms to `_vale_config/styles/config/vocabularies/*/accept.txt` rather than rewording around them
- Use sentence case for headings and plain American English
