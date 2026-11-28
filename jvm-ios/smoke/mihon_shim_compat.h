// Maps the Oneechan shim API that host_smoke.c calls onto the Mangapera app's shim
// (ios/Runner/MihonRuntime/mihon_jvm.h), which has the same callbacks and calls.
#include "mihon_jvm.h"

typedef mihon_jvm_callbacks oc_jvm_callbacks;
#define oc_jvm_start(library, ...) mihon_jvm_start(__VA_ARGS__)
#define oc_jvm_call mihon_jvm_call
#define oc_jvm_fetch_result mihon_jvm_fetch_result
