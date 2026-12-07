#ifndef ZEROVM_ABI_H
#define ZEROVM_ABI_H

#include <stddef.h>
#include <stdint.h>

#if defined(_WIN32)
#  if defined(ZEROVM_CORE_BUILD)
#    define ZVM_API __declspec(dllexport)
#  else
#    define ZVM_API __declspec(dllimport)
#  endif
#else
#  define ZVM_API __attribute__((visibility("default")))
#endif

#ifdef __cplusplus
extern "C" {
#endif

#define ZVM_ABI_VERSION 1u
#define ZVM_ERROR_MESSAGE_CAPACITY 256u

typedef uint64_t zvm_handle;
typedef uint32_t zvm_status;

enum {
    ZVM_STATUS_OK = 0u,
    ZVM_STATUS_INVALID_ARGUMENT = 1u,
    ZVM_STATUS_INVALID_HANDLE = 2u,
    ZVM_STATUS_STALE_HANDLE = 3u,
    ZVM_STATUS_WRONG_HANDLE_TYPE = 4u,
    ZVM_STATUS_INVALID_STATE = 5u,
    ZVM_STATUS_UNSUPPORTED = 6u,
    ZVM_STATUS_INTERNAL = 255u
};

typedef struct zvm_error_info {
    uint32_t abi_version;
    uint32_t struct_size;
    uint32_t code;
    uint32_t reserved;
    char message[ZVM_ERROR_MESSAGE_CAPACITY];
} zvm_error_info;

typedef struct zvm_runtime_options {
    uint32_t abi_version;
    uint32_t struct_size;
    uint64_t flags;
} zvm_runtime_options;

typedef enum zvm_vm_state {
    ZVM_VM_CREATED = 0,
    ZVM_VM_PREPARED = 1,
    ZVM_VM_STARTING = 2,
    ZVM_VM_RUNNING = 3,
    ZVM_VM_STOPPING = 4,
    ZVM_VM_STOPPED = 5,
    ZVM_VM_FAILED = 6,
    ZVM_VM_DESTROYED = 7
} zvm_vm_state;

/* Runtime and VM handles are opaque generation-bearing tokens, never pointers. */
ZVM_API zvm_status zvm_runtime_create(
    const zvm_runtime_options* options,
    zvm_handle* out_runtime,
    zvm_error_info* out_error);

ZVM_API zvm_status zvm_runtime_release(
    zvm_handle runtime,
    zvm_error_info* out_error);

ZVM_API zvm_status zvm_vm_create(
    zvm_handle runtime,
    const uint8_t* spec,
    size_t spec_size,
    zvm_handle* out_vm,
    zvm_error_info* out_error);

ZVM_API zvm_status zvm_vm_start(
    zvm_handle runtime,
    zvm_handle vm,
    zvm_error_info* out_error);

ZVM_API zvm_status zvm_vm_stop(
    zvm_handle runtime,
    zvm_handle vm,
    zvm_error_info* out_error);

ZVM_API zvm_status zvm_vm_get_state(
    zvm_handle runtime,
    zvm_handle vm,
    zvm_vm_state* out_state,
    zvm_error_info* out_error);

ZVM_API zvm_status zvm_vm_destroy(
    zvm_handle runtime,
    zvm_handle vm,
    zvm_error_info* out_error);

#ifdef __cplusplus
}
#endif

#endif
