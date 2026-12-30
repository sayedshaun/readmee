GRADLE := ./gradlew

.DEFAULT_GOAL := help
.PHONY: help setup format lint test check build install release clean

help: ## Show this list
	@awk -F ':.*## ' '/^[a-z]+:.*## / {printf "  make %-9s %s\n", $$1, $$2}' $(MAKEFILE_LIST)

setup: ## Install the git hooks (needs pre-commit)
	pre-commit install --hook-type pre-commit --hook-type pre-push

format: ## Format the Kotlin code
	$(GRADLE) spotlessApply

lint: ## Check formatting and run Android Lint
	$(GRADLE) spotlessCheck lintDebug

test: ## Run the unit tests
	$(GRADLE) testDebugUnitTest

check: ## Everything CI runs: formatting, lint, tests and a debug build
	$(GRADLE) spotlessCheck lintDebug testDebugUnitTest assembleDebug

build: ## Build a debug APK
	$(GRADLE) assembleDebug

install: ## Install the debug build on a connected phone
	$(GRADLE) installDebug

release: ## Build the release APK (signed if app/keystore.properties exists)
	$(GRADLE) assembleRelease

clean: ## Delete build output
	$(GRADLE) clean
