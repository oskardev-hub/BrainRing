#pragma once

// A paired OTA release has one sequence for its manifest, lamp and button.
// Transport thresholds (e.g. credit flow from 2160045) are independent.
#define BRAINRING_PAIRED_RELEASE_SEQUENCE 2160053

#ifndef BRAINRING_RELEASE_SEQUENCE
#define BRAINRING_RELEASE_SEQUENCE BRAINRING_PAIRED_RELEASE_SEQUENCE
#endif
#ifndef BRAINRING_BUTTON_RELEASE
#define BRAINRING_BUTTON_RELEASE BRAINRING_PAIRED_RELEASE_SEQUENCE
#endif
