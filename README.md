# DevFlow

![Backend CI](https://github.com/rahuldev2004/devflow-ai-platform/actions/workflows/backend-ci.yml/badge.svg)
![Frontend CI](https://github.com/rahuldev2004/devflow-ai-platform/actions/workflows/frontend-ci.yml/badge.svg)
![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)

**AI-Powered Developer Productivity & Code Review Platform**

DevFlow connects to a GitHub repository, watches its pull requests, and runs every
changed file through a static-analysis engine plus an AI reviewer. The result is a
dashboard that answers the questions a code review actually cares about: what is
risky in this PR, where is the security exposure, and is this codebase getting
better or worse over time.

![DevFlow Dashboard](docs/images/dashboard.png)
_More views: [Pull Request Detail](docs/images/pr.png) | [Security Analysis](docs/images/security.png) | [Analytics & Trends](docs/images/analytics.png) | [Swagger API](docs/images/swagger.png)_

## Architecture

```mermaid
flowchart LR
    A[Developer] -->|opens PR| B[GitHub]
    B -->|webhook| C[DevFlow API]
    C --> D[Job Queue]
    D --> E[Analysis Engine<br/>44 rules]
    E --> F[Score Calculator]
    F --> G[AI Reviewer]
    G --> H[(PostgreSQL)]
    H --> I[React Dashboard]
```
