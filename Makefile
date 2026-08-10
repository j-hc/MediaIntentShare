.PHONY: all
all: client server

client:
	cd MediaIntentShareClient && \
	./gradlew assembleRelease
	cp ./MediaIntentShareClient/app/build/outputs/apk/release/app-release.apk .

server:
	cd MediaIntentShareServer && \
	RUSTFLAGS="-Zremap-cwd-prefix=" cargo b --profile=release-pr -Zbuild-std=alloc,core,std,panic_abort
	cp ./MediaIntentShareServer/target/release-pr/media-intent-share .
