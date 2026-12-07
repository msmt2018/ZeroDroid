#include "zerovm/abi.h"

#include <cassert>
#include <cstdint>
#include <cstring>

int main() {
    zvm_error_info error{};
    error.abi_version = ZVM_ABI_VERSION;
    error.struct_size = sizeof(error);

    zvm_runtime_options options{};
    options.abi_version = ZVM_ABI_VERSION;
    options.struct_size = sizeof(options);

    zvm_handle runtime = 0;
    assert(zvm_runtime_create(&options, &runtime, &error) == ZVM_STATUS_OK);
    assert(runtime != 0);

    constexpr char spec[] = R"({"schema_id":"zerovm.vm-spec","schema_version":1})";
    zvm_handle vm = 0;
    assert(zvm_vm_create(runtime, reinterpret_cast<const uint8_t*>(spec),
                         sizeof(spec) - 1U, &vm, &error) == ZVM_STATUS_OK);
    assert(vm != 0);

    zvm_vm_state state = ZVM_VM_FAILED;
    assert(zvm_vm_get_state(runtime, vm, &state, &error) == ZVM_STATUS_OK);
    assert(state == ZVM_VM_CREATED);

    assert(zvm_vm_start(runtime, vm, &error) == ZVM_STATUS_UNSUPPORTED);
    assert(std::strstr(error.message, "no real virtualization backend") != nullptr);

    assert(zvm_vm_destroy(runtime, vm, &error) == ZVM_STATUS_OK);
    assert(zvm_vm_get_state(runtime, vm, &state, &error) == ZVM_STATUS_INVALID_HANDLE);
    assert(zvm_runtime_release(runtime, &error) == ZVM_STATUS_OK);
    assert(zvm_runtime_release(runtime, &error) == ZVM_STATUS_INVALID_HANDLE);
    return 0;
}
