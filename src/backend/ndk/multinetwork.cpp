#include <arpa/nameser.h>
#include <dlfcn.h>
#include <endian.h>
#include <netdb.h>
#include <resolv.h>
#include <sys/socket.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cerrno>
#include <string>
#include <system_error>
#include <thread>
#include <vector>

#include "backend.h"

// The native network functions of Android. ATL has one network with the ID of ConnectivityManager. The ID 0 is the default network. A thread of the process does the work of the DNS service.
namespace {

constexpr uint32_t handle_magic = 0xcafed00d, local_nameservers = 0x80000000, flag_no_retry = 1, network_id = 100;
constexpr size_t max_packet = 8 * 1024, max_command = 4096;
constexpr int max_queries = 256;
std::atomic<int> queries;
std::atomic<uint64_t> process_network;

bool valid_handle(uint64_t handle) { return handle == 0 || uint32_t(handle) == handle_magic; }
bool known_network(uint64_t handle)
{
	uint64_t id = (handle >> 32) & ~uint64_t(local_nameservers);
	return id == 0 || id == network_id;
}

int select_network(uint64_t handle)
{
	if (valid_handle(handle) && known_network(handle))
		return 0;
	errno = valid_handle(handle) ? ENONET : EINVAL;
	return -1;
}

bool write_all(int fd, const void *data, size_t size)
{
	for (auto p = static_cast<const char *>(data); size;) {
		ssize_t n = TEMP_FAILURE_RETRY(send(fd, p, size, MSG_NOSIGNAL));
		if (n <= 0)
			return false;
		p += n;
		size -= n;
	}
	return true;
}

int read_all(int fd, void *data, size_t size)
{
	for (auto p = static_cast<char *>(data); size;) {
		ssize_t n = TEMP_FAILURE_RETRY(read(fd, p, size));
		if (n <= 0)
			return n < 0 ? -errno : -EREMOTEIO;
		p += n;
		size -= n;
	}
	return 0;
}

bool write_number(int fd, int32_t number)
{
	uint32_t big = htobe32(number);
	return write_all(fd, &big, sizeof big);
}

int read_number(int fd, int32_t *number)
{
	uint32_t big = 0;
	int rc = read_all(fd, &big, sizeof big);
	*number = be32toh(big);
	return rc;
}

bool valid_query(const std::vector<uint8_t> &query)
{
	ns_msg message;
	ns_rr record;
	return ns_initparse(query.data(), query.size(), &message) == 0 && ns_parserr(&message, ns_s_qd, 0, &record) == 0;
}

void answer_query(int fd, const std::vector<uint8_t> &query, uint32_t flags)
{
	if (!valid_query(query)) {
		write_number(fd, -EINVAL);
		return;
	}
	struct __res_state state = {};
	std::vector<uint8_t> answer(max_packet);
	errno = 0;
	int size = -1;
	if (res_ninit(&state) == 0) {
		if (flags & flag_no_retry)
			state.retry = 1;
		size = res_nsend(&state, query.data(), query.size(), answer.data(), answer.size());
		int error = errno;
		res_nclose(&state);
		errno = error;
	}
	if (size < NS_HFIXEDSZ) {
		write_number(fd, errno ? -errno : -ETIMEDOUT);
		return;
	}
	size = std::min(size, int(answer.size()));
	if (write_number(fd, answer[3] & 0xf) && write_number(fd, size))
		write_all(fd, answer.data(), size);
}

}

EXPORT int android_setsocknetwork(uint64_t network, int) { return select_network(network); }
EXPORT int android_setprocnetwork(uint64_t network)
{
	int rc = select_network(network);
	if (rc == 0)
		process_network = network >> 32 ? network : 0;
	return rc;
}
EXPORT int android_setprocdns(uint64_t network) { return select_network(network); }

EXPORT int android_getprocnetwork(uint64_t *network)
{
	if (!network) {
		errno = EINVAL;
		return -1;
	}
	*network = process_network;
	return 0;
}

EXPORT int android_getprocdns(uint64_t *network)
{
	if (!network) {
		errno = EINVAL;
		return -1;
	}
	*network = uint64_t(network_id) << 32 | handle_magic;
	return 0;
}

// The caller has the addrinfo structure of Bionic, so the shim must do this call.
EXPORT int android_getaddrinfofornetwork(uint64_t network, const char *node, const char *service, const void *hints, void **result)
{
	static auto resolve = reinterpret_cast<int (*)(const char *, const char *, const void *, void **)>(dlsym(RTLD_DEFAULT, "bionic_getaddrinfo"));
	constexpr int bionic_eai_system = 11;
	if (select_network(network) != 0)
		return bionic_eai_system;
	if (!resolve) {
		errno = ENOSYS;
		return bionic_eai_system;
	}
	return resolve(node, service, hints, result);
}

EXPORT int android_res_nsend(uint64_t network, const uint8_t *message, size_t size, uint32_t flags)
{
	if (!valid_handle(network) || !known_network(network))
		return -ENONET;
	// Android sends the query as one base64 command with this limit.
	std::string prefix = "resnsend " + std::to_string(network >> 32) + " " + std::to_string(flags) + " ";
	if (size > max_command || prefix.size() + (size + 2) / 3 * 4 + 1 > max_command)
		return -EMSGSIZE;
	int fds[2];
	if (socketpair(AF_UNIX, SOCK_STREAM | SOCK_CLOEXEC, 0, fds) != 0)
		return -errno;
	if (++queries > max_queries) {
		--queries;
		write_number(fds[1], -EBUSY);
		close(fds[1]);
		return fds[0];
	}
	try {
		std::thread([fd = fds[1], flags, query = std::vector<uint8_t>(message, message + size)] {
			answer_query(fd, query, flags);
			close(fd);
			--queries;
		}).detach();
	} catch (const std::system_error &) {
		--queries;
		close(fds[0]);
		close(fds[1]);
		return -EAGAIN;
	}
	return fds[0];
}

EXPORT int android_res_nquery(uint64_t network, const char *name, int ns_class, int ns_type, uint32_t flags)
{
	if (!valid_handle(network))
		return -ENONET;
	struct __res_state state = {};
	if (res_ninit(&state) != 0)
		return -errno;
	uint8_t query[max_command];
	int size = res_nmkquery(&state, ns_o_query, name, ns_class, ns_type, nullptr, 0, nullptr, query, sizeof query);
	res_nclose(&state);
	return size < 0 ? -EMSGSIZE : android_res_nsend(network, query, size, flags);
}

EXPORT int android_res_nresult(int fd, int *rcode, uint8_t *answer, size_t capacity)
{
	int32_t result = 0, size = 0;
	int rc = read_number(fd, &result);
	if (rc == 0 && result < 0)
		rc = result;
	if (rc == 0) {
		*rcode = result;
		rc = read_number(fd, &size) == 0 ? 0 : -EREMOTEIO;
	}
	if (rc == 0)
		rc = capacity < size_t(size) ? -EMSGSIZE : read_all(fd, answer, size);
	close(fd);
	return rc < 0 ? rc : size;
}

EXPORT void android_res_cancel(int fd) { close(fd); }
