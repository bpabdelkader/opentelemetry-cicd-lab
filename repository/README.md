## Repository Directory

The `repository/` directory stores application artifacts and deployment metadata generated and used by the CI/CD pipelines.

```text
repository/
├── artifacts/
│   └── commercelab/       # Versioned application build artifacts (JAR files)
└── deployments/
    └── commercelab/
        └── current-version # Currently deployed application version
```

- **artifacts/**: Stores versioned build outputs produced by the Jenkins build pipeline.
- **deployments/**: Maintains deployment metadata, including the version currently deployed.

This directory acts as a local artifact repository and deployment state store, shared between Jenkins pipelines and the deployment environment.
