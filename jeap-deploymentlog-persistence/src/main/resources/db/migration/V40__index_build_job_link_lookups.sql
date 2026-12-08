-- IF NOT EXISTS: on a large database, an operator may create them beforehand with CREATE INDEX CONCURRENTLY, under
-- these names, as a plain CREATE INDEX blocks the writes to the table while it is built (see docs/docs-api.md).
-- A build job link published after the deployment (PUT /api/artifact-version, PUT /api/reference) changes the docs
-- API payload of the deployments already recorded with its coordinates or reference identifier; find them by index.
CREATE INDEX IF NOT EXISTS component_version_coordinates_idx ON component_version (coordinates);
CREATE INDEX IF NOT EXISTS deployment_references_reference_identifier_idx ON deployment_references (reference_identifier);
-- The docs API joins the build job links of every deployment it delivers, by reference identifier
CREATE INDEX IF NOT EXISTS reference_reference_identifier_idx ON reference (reference_identifier);
