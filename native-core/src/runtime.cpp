#include "zerovm/abi.h"

#include <atomic>
#include <cstring>
#include <memory>
#include <mutex>
#include <string>
#include <unordered_map>
#include <utility>

namespace {

constexpr uint64_t kTypeShift = 60U;
constexpr uint64_t kPayloadMask = (uint64_t{1} << kTypeShift) - 1U;
constexpr uint64_t kRuntimeType = 1U;
constexpr uint64_t kVmType = 2U;
constexpr size_t kMaxSpecBytes = 1024U * 1024U;

struct Vm {
    explicit Vm(std::string value) : spec(std::move(value)) {}
    std::string spec;
    zvm_vm_state state{ZVM_VM_CREATED};
    std::mutex mutex;
};

struct Runtime {
    std::mutex mutex;
    std::unordered_map<zvm_handle, std::shared_ptr<Vm>> vms;
    bool closing{false};
};

std::atomic<uint64_t> g_next_id{1U};
std::mutex g_registry_mutex;
std::unordered_map<zvm_handle, std::shared_ptr<Runtime>> g_runtimes;

zvm_handle make_handle(uint64_t type) {
    const uint64_t id = g_next_id.fetch_add(1U, std::memory_order_relaxed);
    if (id == 0U || id > kPayloadMask) return 0U;
    return (type << kTypeShift) | id;
}

void set_error(zvm_error_info* out, zvm_status code, const char* message) {
    if (out == nullptr) return;
    std::memset(out, 0, sizeof(*out));
    out->abi_version = ZVM_ABI_VERSION;
    out->struct_size = static_cast<uint32_t>(sizeof(*out));
    out->code = code;
    if (message != nullptr) {
        std::strncpy(out->message, message, ZVM_ERROR_MESSAGE_CAPACITY - 1U);
    }
}

zvm_status fail(zvm_error_info* out, zvm_status code, const char* message) {
    set_error(out, code, message);
    return code;
}

std::shared_ptr<Runtime> find_runtime(zvm_handle handle) {
    if ((handle >> kTypeShift) != kRuntimeType) return {};
    std::lock_guard<std::mutex> lock(g_registry_mutex);
    const auto it = g_runtimes.find(handle);
    return it == g_runtimes.end() ? std::shared_ptr<Runtime>{} : it->second;
}

std::shared_ptr<Vm> find_vm(const std::shared_ptr<Runtime>& runtime, zvm_handle handle) {
    if ((handle >> kTypeShift) != kVmType) return {};
    std::lock_guard<std::mutex> lock(runtime->mutex);
    const auto it = runtime->vms.find(handle);
    return it == runtime->vms.end() ? std::shared_ptr<Vm>{} : it->second;
}

bool valid_error_buffer(const zvm_error_info* error) {
    return error == nullptr ||
        (error->abi_version == ZVM_ABI_VERSION &&
         error->struct_size >= sizeof(zvm_error_info));
}

} // namespace

extern "C" {

zvm_status zvm_runtime_create(const zvm_runtime_options* options,
                              zvm_handle* out_runtime,
                              zvm_error_info* out_error) {
    if (out_runtime == nullptr) return fail(out_error, ZVM_STATUS_INVALID_ARGUMENT, "out_runtime is null");
    *out_runtime = 0U;
    if (!valid_error_buffer(out_error)) return ZVM_STATUS_INVALID_ARGUMENT;
    if (options != nullptr &&
        (options->abi_version != ZVM_ABI_VERSION ||
         options->struct_size < sizeof(zvm_runtime_options))) {
        return fail(out_error, ZVM_STATUS_INVALID_ARGUMENT, "unsupported runtime options ABI");
    }
    try {
        const zvm_handle handle = make_handle(kRuntimeType);
        if (handle == 0U) return fail(out_error, ZVM_STATUS_INTERNAL, "handle space exhausted");
        auto runtime = std::make_shared<Runtime>();
        {
            std::lock_guard<std::mutex> lock(g_registry_mutex);
            g_runtimes.emplace(handle, std::move(runtime));
        }
        *out_runtime = handle;
        set_error(out_error, ZVM_STATUS_OK, "");
        return ZVM_STATUS_OK;
    } catch (...) {
        return fail(out_error, ZVM_STATUS_INTERNAL, "runtime allocation failed");
    }
}

zvm_status zvm_runtime_release(zvm_handle runtime_handle, zvm_error_info* out_error) {
    if (!valid_error_buffer(out_error)) return ZVM_STATUS_INVALID_ARGUMENT;
    std::shared_ptr<Runtime> runtime;
    {
        std::lock_guard<std::mutex> lock(g_registry_mutex);
        const auto it = g_runtimes.find(runtime_handle);
        if (it == g_runtimes.end()) return fail(out_error, ZVM_STATUS_INVALID_HANDLE, "runtime handle is invalid or stale");
        runtime = it->second;
        g_runtimes.erase(it);
    }
    {
        std::lock_guard<std::mutex> lock(runtime->mutex);
        runtime->closing = true;
        for (const auto& entry : runtime->vms) {
            std::lock_guard<std::mutex> vm_lock(entry.second->mutex);
            if (entry.second->state == ZVM_VM_RUNNING ||
                entry.second->state == ZVM_VM_STARTING ||
                entry.second->state == ZVM_VM_STOPPING) {
                entry.second->state = ZVM_VM_STOPPED;
            }
            entry.second->state = ZVM_VM_DESTROYED;
        }
        runtime->vms.clear();
    }
    set_error(out_error, ZVM_STATUS_OK, "");
    return ZVM_STATUS_OK;
}

zvm_status zvm_vm_create(zvm_handle runtime_handle, const uint8_t* spec,
                         size_t spec_size, zvm_handle* out_vm,
                         zvm_error_info* out_error) {
    if (!valid_error_buffer(out_error)) return ZVM_STATUS_INVALID_ARGUMENT;
    if (out_vm == nullptr || spec == nullptr || spec_size == 0U || spec_size > kMaxSpecBytes) {
        return fail(out_error, ZVM_STATUS_INVALID_ARGUMENT, "VM spec is null, empty, or exceeds 1 MiB");
    }
    *out_vm = 0U;
    auto runtime = find_runtime(runtime_handle);
    if (!runtime) return fail(out_error, ZVM_STATUS_INVALID_HANDLE, "runtime handle is invalid or stale");
    try {
        const zvm_handle handle = make_handle(kVmType);
        if (handle == 0U) return fail(out_error, ZVM_STATUS_INTERNAL, "handle space exhausted");
        std::string spec_text(reinterpret_cast<const char*>(spec), spec_size);
        auto vm = std::make_shared<Vm>(std::move(spec_text));
        {
            std::lock_guard<std::mutex> lock(runtime->mutex);
            if (runtime->closing) return fail(out_error, ZVM_STATUS_INVALID_STATE, "runtime is closing");
            runtime->vms.emplace(handle, std::move(vm));
        }
        *out_vm = handle;
        set_error(out_error, ZVM_STATUS_OK, "");
        return ZVM_STATUS_OK;
    } catch (...) {
        return fail(out_error, ZVM_STATUS_INTERNAL, "VM allocation failed");
    }
}

zvm_status zvm_vm_start(zvm_handle runtime_handle, zvm_handle vm_handle,
                        zvm_error_info* out_error) {
    if (!valid_error_buffer(out_error)) return ZVM_STATUS_INVALID_ARGUMENT;
    auto runtime = find_runtime(runtime_handle);
    if (!runtime) return fail(out_error, ZVM_STATUS_INVALID_HANDLE, "runtime handle is invalid or stale");
    auto vm = find_vm(runtime, vm_handle);
    if (!vm) return fail(out_error, ZVM_STATUS_INVALID_HANDLE, "VM handle is invalid, stale, or belongs to another runtime");
    std::lock_guard<std::mutex> lock(vm->mutex);
    if (vm->state != ZVM_VM_CREATED && vm->state != ZVM_VM_STOPPED) {
        return fail(out_error, ZVM_STATUS_INVALID_STATE, "VM can only start from CREATED or STOPPED");
    }
    /* This foundation has no hypervisor backend. Never report a guest as running. */
    return fail(out_error, ZVM_STATUS_UNSUPPORTED, "no real virtualization backend is connected");
}

zvm_status zvm_vm_stop(zvm_handle runtime_handle, zvm_handle vm_handle,
                       zvm_error_info* out_error) {
    if (!valid_error_buffer(out_error)) return ZVM_STATUS_INVALID_ARGUMENT;
    auto runtime = find_runtime(runtime_handle);
    if (!runtime) return fail(out_error, ZVM_STATUS_INVALID_HANDLE, "runtime handle is invalid or stale");
    auto vm = find_vm(runtime, vm_handle);
    if (!vm) return fail(out_error, ZVM_STATUS_INVALID_HANDLE, "VM handle is invalid, stale, or belongs to another runtime");
    std::lock_guard<std::mutex> lock(vm->mutex);
    if (vm->state == ZVM_VM_STOPPED || vm->state == ZVM_VM_CREATED) {
        set_error(out_error, ZVM_STATUS_OK, "");
        return ZVM_STATUS_OK;
    }
    if (vm->state != ZVM_VM_RUNNING) {
        return fail(out_error, ZVM_STATUS_INVALID_STATE, "VM is not in a stoppable state");
    }
    return fail(out_error, ZVM_STATUS_UNSUPPORTED, "no real virtualization backend is connected");
}

zvm_status zvm_vm_get_state(zvm_handle runtime_handle, zvm_handle vm_handle,
                            zvm_vm_state* out_state, zvm_error_info* out_error) {
    if (!valid_error_buffer(out_error)) return ZVM_STATUS_INVALID_ARGUMENT;
    if (out_state == nullptr) return fail(out_error, ZVM_STATUS_INVALID_ARGUMENT, "out_state is null");
    auto runtime = find_runtime(runtime_handle);
    if (!runtime) return fail(out_error, ZVM_STATUS_INVALID_HANDLE, "runtime handle is invalid or stale");
    auto vm = find_vm(runtime, vm_handle);
    if (!vm) return fail(out_error, ZVM_STATUS_INVALID_HANDLE, "VM handle is invalid, stale, or belongs to another runtime");
    std::lock_guard<std::mutex> lock(vm->mutex);
    *out_state = vm->state;
    set_error(out_error, ZVM_STATUS_OK, "");
    return ZVM_STATUS_OK;
}

zvm_status zvm_vm_destroy(zvm_handle runtime_handle, zvm_handle vm_handle,
                          zvm_error_info* out_error) {
    if (!valid_error_buffer(out_error)) return ZVM_STATUS_INVALID_ARGUMENT;
    auto runtime = find_runtime(runtime_handle);
    if (!runtime) return fail(out_error, ZVM_STATUS_INVALID_HANDLE, "runtime handle is invalid or stale");
    std::shared_ptr<Vm> vm;
    {
        std::lock_guard<std::mutex> lock(runtime->mutex);
        const auto it = runtime->vms.find(vm_handle);
        if (it == runtime->vms.end()) return fail(out_error, ZVM_STATUS_INVALID_HANDLE, "VM handle is invalid or stale");
        vm = it->second;
    }
    {
        std::lock_guard<std::mutex> lock(vm->mutex);
        if (vm->state == ZVM_VM_RUNNING || vm->state == ZVM_VM_STARTING ||
            vm->state == ZVM_VM_STOPPING) {
            return fail(out_error, ZVM_STATUS_INVALID_STATE, "stop VM before destroy");
        }
        vm->state = ZVM_VM_DESTROYED;
    }
    {
        std::lock_guard<std::mutex> lock(runtime->mutex);
        runtime->vms.erase(vm_handle);
    }
    set_error(out_error, ZVM_STATUS_OK, "");
    return ZVM_STATUS_OK;
}

} // extern "C"
