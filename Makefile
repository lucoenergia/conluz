.PHONY: help run debug

.DEFAULT_GOAL := help

# Optional env file whose variables are all exported before starting, e.g. ENV_FILE=deploy/.env. They override the
# local profile wherever they set the same property. Empty, nothing is loaded.
ENV_FILE ?=

load_env_file = set -a; \
	if [ -n "$(ENV_FILE)" ]; then \
		if [ ! -f "$(ENV_FILE)" ]; then echo "ENV_FILE not found: $(ENV_FILE)" >&2; exit 1; fi; \
		eval "$$(cat "$(ENV_FILE)")"; \
	fi; \
	set +a

help: ## Show the available commands
	@echo "Usage: make <command> [ENV_FILE=path]"
	@echo
	@grep -E '^[a-zA-Z_-]+:.*## ' $(MAKEFILE_LIST) | awk 'BEGIN {FS = ":.*## "} {printf "  %-8s %s\n", $$1, $$2}'
	@echo
	@echo "run and debug use the 'local' Spring profile. With ENV_FILE=path (e.g. ENV_FILE=deploy/.env), every"
	@echo "variable in that file is exported first and overrides the profile wherever both set the same property."
	@echo "Values with spaces must be quoted."

run: ## Start the application locally with the 'local' profile
	@$(load_env_file); ./gradlew bootRun --args='--spring.profiles.active=local'

debug: ## Same as run, waiting for a debugger to attach on port 5005
	@$(load_env_file); ./gradlew bootRun --debug-jvm --args='--spring.profiles.active=local'
