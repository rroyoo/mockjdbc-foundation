# Open-Source Launch Roadmap

Last updated: 2026-12-04

## Purpose and scope

This roadmap prepares MockJDBC for public adoption: users should be able to understand the project, consume its Maven artifacts, follow a working example, and contribute changes.

MockJDBC is a debugging and testing tool. It is not intended to be deployed in production. This roadmap does not make production deployment readiness or complete JDBC API parity a launch requirement. Documentation must state the supported JDBC surface and known limitations clearly. Because debugging may involve realistic data, document what query parameters and results can be captured and where those events are sent.

The JDBC implementation backlog in [`next-steps.md`](next-steps.md) is separate. Beta publication and artifact validation are complete; the remaining community-onboarding work can continue alongside technical improvements.

Statuses: `done`, `partial`, `open`, `deferred`, `blocked`.

## Current baseline

### Done

- The Maven reactor contains the reusable `mockjdbc-proto`, `mockjdbc-mock`, `mockjdbc-proxy`, and `mockjdbc-wiremock` modules.
- GitHub Actions builds and tests the reactor and standalone sample, checks Protobuf compatibility, and runs CodeQL.
- `mockjdbc-spring-users` provides a working example, including an end-to-end record/replay test.
- Engineering documentation includes the module status matrix, JDBC support matrix, architecture decisions, and integration validation evidence.
- A pull request template is present.
- Apache License 2.0 is in place (`LICENSE`), and the parent POM carries publication metadata (`name`, `description`, `url`, `licenses`, `developers`, `scm`), inherited by every reactor module, plus per-module `name`/`description`.
- The repository has a root `README.md`, `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, and `SECURITY.md`.
- GitHub issue forms exist for bug reports, documentation issues, and feature requests, plus a `config.yml` linking to private security reporting and Discussions.
- The GitHub repository description and topics are set, and Discussions is enabled.
- A Docusaurus documentation site exists under `website/`, builds successfully, and deploys to GitHub Pages via `.github/workflows/docs-deploy.yml`; the repository homepage is set to the live site URL.
- The first beta, `0.1.0-beta.1`, was published to Maven Central on 2026-11-27. The POMs for `mockjdbc-proto`, `mockjdbc-mock`, `mockjdbc-proxy`, and `mockjdbc-wiremock` are available at the published coordinates.

### Partial

- The beta launch is underway; the project still needs external onboarding feedback and community outreach.

### Open

- A custom social preview image for the repository is still the GitHub default (cosmetic, non-blocking).

## Roadmap

### 1. Define the public project contract (`done`)

- [x] Confirm the project description, audience, name, and supported debugging/testing use cases.
- [x] Choose and add an open-source license before inviting external contributions. **Decision: Apache License 2.0.**
- [x] Decide which modules will be published in the first beta and describe their maturity and limitations. **Decision: `mockjdbc-proto`, `mockjdbc-mock`, `mockjdbc-proxy`, `mockjdbc-wiremock`; `mockjdbc-spring-users` stays a sample, not a published artifact.**
- [x] Define the versioning policy, including whether the first public version is `0.x` or `1.0.0` beta. **Decision: start at `0.1.0-beta.1`; while in beta, each release-worthy change advances `beta.N` without changing the base version or automatically creating `1.0.0`.**
- [x] Confirm ownership of the Maven Central namespace for the existing `io.github.rroyoo.mockjdbc` coordinates. **Verified** via Sonatype Central Portal GitHub login (`io.github.rroyoo` namespace is `Verified`). Release credentials are managed as protected GitHub Actions environment secrets and are never committed to the repository.

**Exit criteria:** the repository states what MockJDBC is for, what it does not support, which modules are offered, and under what license and versioning policy.

### 2. Make the repository welcoming to users and contributors (`partial`)

- [x] Add a root `README.md` with the problem statement, a record/replay diagram, beta status, module overview, quick install/use example, documentation link, and known limitations.
- [x] Add `CONTRIBUTING.md`, `CODE_OF_CONDUCT.md`, `SECURITY.md`, and a support guide with clear reporting channels.
- [x] Add issue forms or templates for bugs, documentation problems, and feature requests. Keep the existing pull request template and align it with the contributor guide.
- [x] Set the GitHub repository description, topics, website URL, and enable Discussions.
- [ ] Replace the stock repository social preview with a custom image.
- [x] Make the README example reproducible from published Maven coordinates (`0.1.0-beta.1`).

**Exit criteria:** a first-time visitor can quickly assess the project, run the introductory example, report an issue, and understand how to contribute.

### 3. Build and publish user documentation with Docusaurus (`done`)

- [x] Create a Docusaurus user-documentation site, under `website/`, separate from the engineering ADRs and repository-maintenance documents in `docs/`. **Docusaurus 3.10.0, classic preset, plain JavaScript, `@docusaurus/theme-mermaid` and `docusaurus-lunr-search` (offline search, no Algolia).**
- [x] Organize the guide around user tasks:
  - What MockJDBC does and how capture/replay works (`website/docs/intro.md`).
  - Getting started with the mock JDBC driver (`website/docs/getting-started/installation.md`, `.../replaying-with-the-mock-driver.md`).
  - Capturing JDBC activity with the proxy agent (`website/docs/getting-started/capturing-with-the-proxy-agent.md`).
  - Replaying queries through the WireMock bridge (`website/docs/guides/wiremock-bridge.md`).
  - A complete record-to-replay tutorial based on `mockjdbc-spring-users` (`website/docs/guides/end-to-end-tutorial.md`).
  - Configuration reference, supported JDBC surface, known limitations, and troubleshooting (`website/docs/reference/*`).
  - Contributing and release-status information (`website/docs/contributing.md`).
- [x] Use executable examples from the sample project where possible, so documentation does not drift from tested behavior. Content is sourced from the existing module READMEs, `docs/jdbc-supported-surface.md`, `docs/module-status-matrix.md`, and `mockjdbc-spring-users`' own test/README commands rather than invented.
- [x] Make English the initial documentation language. **Decision: translations are deferred until the English guides have been live and reviewed by real users; no action needed now.**
- [x] Add a GitHub Actions check that builds the site on pull requests and deploys it to GitHub Pages after changes land on the default branch. Pull requests must validate the site without publishing it. **`.github/workflows/docs-deploy.yml`: `test-deploy` job builds-only on PRs touching `website/**`; `build`+`deploy` jobs run on push to `main` and publish via `actions/upload-pages-artifact` + `actions/deploy-pages`.**
- [x] Configure the Docusaurus `url`/`baseUrl` for the repository's eventual Pages URL and add that URL to the repository metadata and root README. **`url: https://rroyoo.github.io`, `baseUrl: /mockjdbc-foundation/`. GitHub Pages enabled with `build_type: workflow`; repository homepage set to `https://rroyoo.github.io/mockjdbc-foundation/`; root `README.md` links to the live site.**

**Exit criteria:** the site builds in CI, is available from the repository, and a new user can complete the end-to-end tutorial by following it without undocumented local setup. **Met**: the main-branch build and GitHub Pages deployment succeeded, and the published site returned HTTP 200.

### 4. Prepare and validate Maven beta artifacts (`done`)

- [x] Decide the exact artifact set. The likely set is the parent POM plus the reusable reactor modules; keep `mockjdbc-spring-users` as a sample rather than a published library. **Confirmed: `mockjdbc` (parent), `mockjdbc-proto`, `mockjdbc-mock`, `mockjdbc-proxy`, `mockjdbc-wiremock`.**
- [x] Complete inherited Maven metadata: project name and description, URL, license, SCM, developers, and any other Central-required fields.
- [x] Configure source and Javadoc JARs and artifact signing for publishable JAR modules. Done via the `release` Maven profile in `mockjdbc/pom.xml` (`maven-source-plugin`, `maven-javadoc-plugin`, `maven-gpg-plugin`), activated only with `-Prelease`; verified locally (sources/javadoc jars generate correctly, GPG signing fails as expected without a key).
- [x] Configure publication through the Maven Central Portal, keeping credentials in protected GitHub Actions secrets or environments. Done via `central-publishing-maven-plugin` (`autoPublish=false`) and the `.github/workflows/release.yml` workflow, gated behind a `maven-central-release` GitHub Environment.
- [x] Configure Conventional Commit release automation. `.github/workflows/release-please.yml` creates or updates a release pull request with the beta version and changelog; merging it creates a GitHub prerelease/tag, which triggers Maven Central staging.
- [x] Publish only from an intentional version tag or an explicit manual release dispatch. Do not publish from pull requests or ordinary CI builds. The workflow is gated by the `maven-central-release` environment; configure environment reviewers if approval is required before credentials are released. `autoPublish=false` means every staged bundle still needs a manual "Publish" click in Central Portal.
- [x] Test the released coordinates from a clean consumer project that does not depend on reactor outputs or pre-installed snapshot artifacts; also run the sample against those published coordinates. **Verified 2026-12-04:** the isolated clean-consumer smoke test passed (1/1); the sample's `mvn -B -ntp -Dmockjdbc.version=0.1.0-beta.1 -Dmaven.repo.local=<isolated-repo> verify` passed all 24 tests, including the end-to-end record/replay test, with no failures or skips. The isolated sample checkout staged the published `mockjdbc-wiremock` 0.1.0-beta.1 JAR at the Compose bridge mount path and used `.proto` sources from the `v0.1.0-beta.1` tag; no reactor-built bridge JAR was used. The resolved Maven MockJDBC coordinates were `0.1.0-beta.1`, with no `SNAPSHOT` dependencies.
- [x] Make the sample E2E stage `mockjdbc-wiremock` from the Maven coordinate selected by `mockjdbc.version` instead of mounting a sibling reactor `target/` JAR. **Verified 2026-12-04:** `mvn -B -ntp -Dmockjdbc.version=0.1.0-beta.1 -Dmaven.repo.local=<isolated-repo> clean verify` resolved the published bridge and passed all 24 tests; default `mvn -B -ntp clean verify` resolved the locally installed `0.1.0-SNAPSHOT` and also passed all 24 tests. Both runs passed the E2E test with no failures or skips. The staging goal can also be invoked directly before manual Compose startup and overwrites the staged file to honor the selected version. Compose compiles descriptors from the checked-out `.proto` sources.
- [x] Document module-specific runtime requirements, especially the WireMock extension packaging and its provided WireMock/gRPC runtime dependencies. See [`mockjdbc-wiremock/README.md`](../mockjdbc/mockjdbc-wiremock/README.md#packaging-and-runtime-requirements-for-publication).
- [x] Treat every Central beta version as permanent and immutable. Use a new version for each beta (for example, `0.1.0-beta.1`, `0.1.0-beta.2`); use a non-Central repository for disposable builds. The Release Please manifest now records `0.1.0-beta.1`; the parent POM's CI-friendly `revision` property defaults to `0.1.0-SNAPSHOT` for local/dev builds, while the release workflow overrides it with `-Drevision=<tag-derived-version>`.

**First beta publication:** `v0.1.0-beta.1` was released on 2026-11-27. The release workflow stages artifacts through the Central Portal; because `autoPublish=false`, a maintainer must still manually publish each staged bundle. Release credentials remain in the protected GitHub environment and must not be committed.

**Exit criteria:** all intended artifacts resolve in a clean consumer project, their metadata and signatures are valid, and the sample runs using those published coordinates. **Met:** all four published artifacts resolved in the isolated consumer, and the sample passed against the published beta coordinates.

### 5. Launch the beta and invite the community (`partial`)

- [x] Publish `0.1.0-beta.1` with installation instructions, module coordinates, release notes, and known limitations.
- [x] Link the Docusaurus site from the root README and GitHub repository metadata.
- [x] Add published Maven coordinates to the root README and document the release in `CHANGELOG.md`.
- [x] Enable GitHub Discussions.
- [ ] Create a small set of actionable `good first issue` and `help wanted` issues.
- [ ] Announce the release in relevant Java, JDBC, database-testing, and developer-tool communities without promising unsupported behavior.
- [ ] Track onboarding problems, documentation feedback, external issues, forks, and contributions. Treat stars as a useful discovery signal, not the primary measure of user success.

**Exit criteria:** an external user can install the beta, follow the tutorial, understand its limitations, and find a clear route to ask questions or contribute.

### 6. Iterate from beta feedback (`deferred`)

- [ ] Use external usage and issue reports to prioritize documentation fixes and debugging/test-use improvements.
- [ ] Maintain release notes and update the support matrix when behavior changes.
- [ ] Define explicit exit criteria for a stable release based on a reliable user workflow, compatibility expectations, and resolved beta feedback.

**Exit criteria:** maintainers can explain what changes between beta releases and what evidence is required before declaring a stable API. Full JDBC parity and production deployment are not required unless the project scope changes.

## Sequencing and decisions

- License and public scope decisions must precede external contributions and public artifact publication.
- The root README and Docusaurus site now document the published beta coordinates.
- The first beta is published; clean-consumer resolution and the sample's end-to-end run against published beta coordinates passed on 2026-12-04.
- The existing reactor/sample CI is the foundation. Add documentation and release workflows without replacing the current test, Protobuf compatibility, or CodeQL checks.
- Data masking and bridge retries may be considered based on debugging use cases, but production deployment readiness is not a launch gate. Documentation must still explain the handling of captured SQL, parameters, and results.

## References

- [Docusaurus: deploy to GitHub Pages](https://docusaurus.io/docs/deployment#deploying-to-github-pages)
- [Maven Central publishing requirements](https://central.sonatype.org/publish/requirements/)
- [Maven Central immutability policy](https://central.sonatype.org/publish/requirements/immutability/)
