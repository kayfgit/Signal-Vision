## My standards for every project

* Use git: small commits, one branch per task, never commit to main directly
* Every project needs: formatter, linter, type checking (if the language has it), tests, GitHub Actions CI
* If a project is missing any of these, tell me and offer to add them
* Write tests with every feature; for bugs, write a failing test first
* Secrets go in .env, which must be in .gitignore
* Add CHANGELOG.md to every project depicting everything that changed from the last version, and if a project has a release, put the changelog on every release
* Whenever you open a pull request, turn on Auto-fix for it right away (CI failures, merge conflicts and review comments), without asking first
* If at anytime you encounter a bug/issue with something not made by you or me (like making a project using the Rune framework and finding an issue with it), either offer to open an issue for that specific bug/issue, or offer to attempt to fix it and open a pull request to the project (if it allows pull requests, otherwise, open an issue)
* If I ask for something like "The best tools for X", please don't be afraid of asking to install the tools you need, either that or install the tools yourself (And warn me that you are doing so)
* Feel free to test however you like and how you feel most comfortable. I don't mind at all

## Human TL;DR

Anything longer than a few lines that a person will read starts with a short "TL;DR" in plain, non-technical words, with the detailed version below it (for agents and for anyone who wants the specifics). This applies to pull requests, issues, READMEs, changelog entries for a release, and my chat replies after complex features, investigations or bug fixes.

* 2-4 bullets: what's wrong or what changed, how it was found or why it matters, and the fix or what to do next.
* No jargon, file paths or code in the TL;DR unless it's unavoidable; those go in the details.
* The TL;DR never says anything the details don't back up.
* Skip it where it adds nothing: short replies, one-line commits, small changelog lines.

