# Repository Workflow Rules

## Git Commit & Push

- After completing code, resource, or configuration changes in this repository and verifying that the build and test suite (`mvn test`) pass, always stage, commit, and push the changes to the tracked remote branch (`origin/master` or the current branch's upstream).
- Use concise conventional commit messages matching repository history (e.g., `feat:`, `fix:`, `refactor:`, `refactor,feat:`).
- Do not commit or push if tests are failing, or if changes are only an unapproved plan/proposal.
