.PHONY: build-image test-e2e test-upgrade e2e check-compatibility

BASE_REF ?= main
GAMMA_UPGRADE_IMAGE ?= ghcr.io/cthit/gamma@sha256:61ce1735b1133d43ad754d6ed45de07c7bc5173571c5fd4911b2bfbd269dee8f

build-image:
	@echo "Building Gamma Docker image..."
	./gradlew bootBuildImage
	docker image tag app:latest gamma-app:test

check-compatibility:
	git diff --exit-code --no-renames --diff-filter=DMT "$(BASE_REF)" -- app/src/main/resources/db/migration
	web/node_modules/.bin/buf breaking proto --against ".git#ref=$(BASE_REF),subdir=proto"

test-upgrade:
	cd e2e && GAMMA_UPGRADE_IMAGE="$(GAMMA_UPGRADE_IMAGE)" pnpm exec playwright test --config playwright.upgrade.config.ts $(E2E_ARGS)

test-e2e:
ifdef GAMMA_VERSION
	@echo "Pulling Gamma Docker image from ghcr.io with version $(GAMMA_VERSION)..."
	docker pull ghcr.io/cthit/gamma:$(GAMMA_VERSION)
	docker image tag ghcr.io/cthit/gamma:$(GAMMA_VERSION) gamma-app:test
	@echo "Running e2e tests with Gamma version $(GAMMA_VERSION)..."
	cd e2e && pnpm exec playwright test $(E2E_ARGS)
else
	@echo "Running e2e tests..."
	cd e2e && pnpm exec playwright test $(E2E_ARGS)
endif

e2e:
ifdef GAMMA_VERSION
	$(MAKE) test-e2e
else
	$(MAKE) build-image test-e2e
endif
	@echo "E2E tests completed!"
