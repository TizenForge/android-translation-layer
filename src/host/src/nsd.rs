//! DNS-SD for `android.net.nsd.NsdManager` with the mDNS daemon of the TV through its client library `libdns_sd`.
//! The desktop uses the libdns_sd of Avahi, if it has one. One thread calls all functions of an operation.

use std::collections::VecDeque;
use std::ffi::{CStr, c_char, c_int, c_uchar, c_void};
use std::net::{Ipv4Addr, Ipv6Addr};
use std::sync::OnceLock;

use crate::backend::log;

type Ref = *mut c_void;
type Error = i32;
type BrowseReply = unsafe extern "C" fn(Ref, u32, u32, Error, *const c_char, *const c_char, *const c_char, *mut c_void);
type ResolveReply = unsafe extern "C" fn(Ref, u32, u32, Error, *const c_char, *const c_char, u16, u16, *const c_uchar, *mut c_void);
type AddressReply = unsafe extern "C" fn(Ref, u32, u32, Error, *const c_char, *const libc::sockaddr, u32, *mut c_void);
type RegisterReply = unsafe extern "C" fn(Ref, u32, Error, *const c_char, *const c_char, *const c_char, *mut c_void);

const FLAG_ADD: u32 = 0x2;
const IPV4: u32 = 0x1;

type Browse = unsafe extern "C" fn(*mut Ref, u32, u32, *const c_char, *const c_char, BrowseReply, *mut c_void) -> Error;
type Resolve = unsafe extern "C" fn(*mut Ref, u32, u32, *const c_char, *const c_char, *const c_char, ResolveReply, *mut c_void) -> Error;
type Address = unsafe extern "C" fn(*mut Ref, u32, u32, u32, *const c_char, AddressReply, *mut c_void) -> Error;
#[rustfmt::skip]
type Register = unsafe extern "C" fn(*mut Ref, u32, u32, *const c_char, *const c_char, *const c_char, *const c_char, u16, u16,
    *const c_void, RegisterReply, *mut c_void) -> Error;

struct DnsSd {
    browse: Browse,
    resolve: Resolve,
    address: Address,
    register: Register,
    socket: unsafe extern "C" fn(Ref) -> c_int,
    process: unsafe extern "C" fn(Ref) -> Error,
    free: unsafe extern "C" fn(Ref),
}

fn dns_sd() -> Option<&'static DnsSd> {
    static DNS_SD: OnceLock<Option<DnsSd>> = OnceLock::new();
    DNS_SD
        .get_or_init(|| {
            let library = [c"libdns_sd.so", c"libdns_sd.so.1"].iter().find_map(|name| {
                // SAFETY: the name is a C string, and the runtime never unloads the library.
                let library = unsafe { libc::dlopen(name.as_ptr(), libc::RTLD_NOW) };
                (!library.is_null()).then_some(library)
            })?;
            let symbol = |name: &CStr| {
                // SAFETY: the handle comes from dlopen, and the name is a C string.
                let address = unsafe { libc::dlsym(library, name.as_ptr()) };
                (!address.is_null()).then_some(address)
            };
            // SAFETY: the symbols have the types of dns_sd.h.
            unsafe {
                Some(DnsSd {
                    browse: std::mem::transmute::<*mut c_void, Browse>(symbol(c"DNSServiceBrowse")?),
                    resolve: std::mem::transmute::<*mut c_void, Resolve>(symbol(c"DNSServiceResolve")?),
                    address: std::mem::transmute::<*mut c_void, Address>(symbol(c"DNSServiceGetAddrInfo")?),
                    register: std::mem::transmute::<*mut c_void, Register>(symbol(c"DNSServiceRegister")?),
                    socket: std::mem::transmute::<*mut c_void, unsafe extern "C" fn(Ref) -> c_int>(symbol(c"DNSServiceRefSockFD")?),
                    process: std::mem::transmute::<*mut c_void, unsafe extern "C" fn(Ref) -> Error>(symbol(c"DNSServiceProcessResult")?),
                    free: std::mem::transmute::<*mut c_void, unsafe extern "C" fn(Ref)>(symbol(c"DNSServiceRefDeallocate")?),
                })
            }
        })
        .as_ref()
}

/// An operation with its replies. Each reply is an event: its kind and its fields, each with a NUL after it.
pub struct Operation {
    api: &'static DnsSd,
    refs: Vec<Ref>,
    events: VecDeque<Vec<u8>>,
    // The port and the TXT record of a resolve, until the address comes.
    record: Option<Vec<u8>>,
    resolved: bool,
}

impl Operation {
    fn new(api: &'static DnsSd) -> Box<Operation> {
        Box::new(Operation { api, refs: Vec::new(), events: VecDeque::new(), record: None, resolved: false })
    }

    fn push(&mut self, fields: &[&[u8]]) {
        self.events.push_back(event(fields));
    }

    fn failed(&mut self, code: Error) {
        self.push(&[b"error", code.to_string().as_bytes()]);
    }

    fn start(mut self: Box<Operation>, call: impl FnOnce(&DnsSd, *mut Ref, *mut c_void) -> Error) -> *mut Operation {
        let context = (&mut *self as *mut Operation).cast();
        let mut service = std::ptr::null_mut();
        let status = call(self.api, &mut service, context);
        if status != 0 {
            log!("nsd: start: {status}");
            return std::ptr::null_mut();
        }
        self.refs.push(service);
        Box::into_raw(self)
    }
}

impl Drop for Operation {
    fn drop(&mut self) {
        for service in self.refs.drain(..) {
            // SAFETY: each ref comes from a successful call of libdns_sd and is freed once.
            unsafe { (self.api.free)(service) };
        }
    }
}

fn event(fields: &[&[u8]]) -> Vec<u8> {
    let mut event = Vec::new();
    for field in fields {
        event.extend_from_slice(field);
        event.push(0);
    }
    event
}

/// # Safety
/// `value` is null or a C string.
unsafe fn bytes<'a>(value: *const c_char) -> &'a [u8] {
    if value.is_null() {
        return b"";
    }
    // SAFETY: the caller gives a C string.
    unsafe { CStr::from_ptr(value) }.to_bytes()
}

/// # Safety
/// `context` is the operation of the call.
unsafe fn operation<'a>(context: *mut c_void) -> &'a mut Operation {
    // SAFETY: the operation lives while its refs exist, and only the thread of atltv_nsd_next runs the replies.
    unsafe { &mut *context.cast::<Operation>() }
}

unsafe extern "C" fn browsed(
    _: Ref,
    flags: u32,
    _: u32,
    error: Error,
    name: *const c_char,
    kind: *const c_char,
    domain: *const c_char,
    context: *mut c_void,
) {
    // SAFETY: libdns_sd gives the context of the call and C strings.
    let (operation, name, kind, domain) = unsafe { (operation(context), bytes(name), bytes(kind), bytes(domain)) };
    match error {
        0 => operation.push(&[if flags & FLAG_ADD != 0 { b"found" } else { b"lost" }, name, kind, domain]),
        code => operation.failed(code),
    }
}

unsafe extern "C" fn resolved(
    _: Ref,
    _: u32,
    interface: u32,
    error: Error,
    _: *const c_char,
    host: *const c_char,
    port: u16,
    txt_length: u16,
    txt: *const c_uchar,
    context: *mut c_void,
) {
    // SAFETY: libdns_sd gives the context of the call.
    let operation = unsafe { operation(context) };
    if error != 0 {
        return operation.failed(error);
    }
    if operation.record.is_some() || operation.resolved {
        return;
    }
    let txt = if txt.is_null() {
        &[][..]
    } else {
        // SAFETY: libdns_sd gives txt_length bytes at txt.
        unsafe { std::slice::from_raw_parts(txt, txt_length.into()) }
    };
    let mut record = event(&[u16::from_be(port).to_string().as_bytes()]);
    record.extend_from_slice(txt);
    operation.record = Some(record);
    let mut service = std::ptr::null_mut();
    // SAFETY: the host is a C string, and the operation outlives the new ref.
    let status = unsafe { (operation.api.address)(&mut service, 0, interface, IPV4, host, addressed, context) };
    if status != 0 {
        return operation.failed(status);
    }
    operation.refs.push(service);
}

unsafe extern "C" fn addressed(
    _: Ref,
    flags: u32,
    _: u32,
    error: Error,
    _: *const c_char,
    address: *const libc::sockaddr,
    _: u32,
    context: *mut c_void,
) {
    // SAFETY: libdns_sd gives the context of the call.
    let operation = unsafe { operation(context) };
    if error != 0 {
        return operation.failed(error);
    }
    if flags & FLAG_ADD == 0 || address.is_null() {
        return;
    }
    // SAFETY: libdns_sd gives a socket address of its family.
    let text = match unsafe { (*address).sa_family } as c_int {
        libc::AF_INET => {
            // SAFETY: the family says that it is a sockaddr_in.
            let address = unsafe { &*address.cast::<libc::sockaddr_in>() };
            Ipv4Addr::from(u32::from_be(address.sin_addr.s_addr)).to_string()
        }
        libc::AF_INET6 => {
            // SAFETY: the family says that it is a sockaddr_in6.
            let address = unsafe { &*address.cast::<libc::sockaddr_in6>() };
            Ipv6Addr::from(address.sin6_addr.s6_addr).to_string()
        }
        _ => return,
    };
    if let Some(record) = operation.record.take() {
        let mut resolved = event(&[b"resolved", text.as_bytes()]);
        resolved.extend_from_slice(&record);
        operation.events.push_back(resolved);
        operation.resolved = true;
    }
}

unsafe extern "C" fn registered(
    _: Ref,
    _: u32,
    error: Error,
    name: *const c_char,
    kind: *const c_char,
    domain: *const c_char,
    context: *mut c_void,
) {
    // SAFETY: libdns_sd gives the context of the call and C strings.
    let (operation, name, kind, domain) = unsafe { (operation(context), bytes(name), bytes(kind), bytes(domain)) };
    match error {
        0 => operation.push(&[b"registered", name, kind, domain]),
        code => operation.failed(code),
    }
}

/// # Safety
/// `kind` is a C string.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_nsd_browse(kind: *const c_char) -> *mut Operation {
    let Some(api) = dns_sd() else { return std::ptr::null_mut() };
    Operation::new(api).start(|api, service, context| {
        // SAFETY: the caller gives a C string, and the operation outlives its ref.
        unsafe { (api.browse)(service, 0, 0, kind, std::ptr::null(), browsed, context) }
    })
}

/// # Safety
/// `name`, `kind` and `domain` are C strings, and `domain` can be null.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_nsd_resolve(name: *const c_char, kind: *const c_char, domain: *const c_char) -> *mut Operation {
    let Some(api) = dns_sd() else { return std::ptr::null_mut() };
    let domain = if domain.is_null() { c"local.".as_ptr() } else { domain };
    Operation::new(api).start(|api, service, context| {
        // SAFETY: the caller gives C strings, and the operation outlives its ref.
        unsafe { (api.resolve)(service, 0, 0, name, kind, domain, resolved, context) }
    })
}

/// # Safety
/// `name` and `kind` are C strings, and `txt` has `txt_length` bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_nsd_register(
    name: *const c_char,
    kind: *const c_char,
    port: u16,
    txt: *const c_void,
    txt_length: u16,
) -> *mut Operation {
    let Some(api) = dns_sd() else { return std::ptr::null_mut() };
    let null = std::ptr::null();
    Operation::new(api).start(|api, service, context| {
        // SAFETY: the caller gives C strings and the record, and the operation outlives its ref.
        unsafe { (api.register)(service, 0, 0, name, kind, null, null, port.to_be(), txt_length, txt, registered, context) }
    })
}

/// Waits at most `timeout` ms for the next event and writes it to `out`. Gives the length of the event, 0 without an
/// event, or -1 when the connection to the daemon ended or the event is longer than `size`.
///
/// # Safety
/// `operation` comes from a start function of this module, and `out` has `size` bytes.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_nsd_next(operation: *mut Operation, out: *mut u8, size: usize, timeout: c_int) -> isize {
    // SAFETY: the caller gives a live operation and calls only from its thread.
    let operation = unsafe { &mut *operation };
    if operation.events.is_empty() {
        let mut fds: Vec<libc::pollfd> = operation
            .refs
            .iter()
            // SAFETY: each ref is live.
            .map(|service| libc::pollfd { fd: unsafe { (operation.api.socket)(*service) }, events: libc::POLLIN, revents: 0 })
            .collect();
        // SAFETY: the array has one entry for each ref.
        let ready = unsafe { libc::poll(fds.as_mut_ptr(), fds.len() as libc::nfds_t, timeout) };
        if ready < 0 {
            return -1;
        }
        let ready: Vec<Ref> = fds.iter().zip(&operation.refs).filter(|(fd, _)| fd.revents != 0).map(|(_, service)| *service).collect();
        for service in ready {
            // SAFETY: the ref is live, and the replies run on this thread.
            let status = unsafe { (operation.api.process)(service) };
            if status != 0 {
                operation.failed(status);
            }
        }
    }
    let Some(event) = operation.events.pop_front() else { return 0 };
    if event.len() > size {
        return -1;
    }
    // SAFETY: out has size bytes.
    unsafe { std::ptr::copy_nonoverlapping(event.as_ptr(), out, event.len()) };
    event.len() as isize
}

/// Ends the operation. A registration ends its service.
///
/// # Safety
/// `operation` comes from a start function of this module, and no other call uses it.
#[unsafe(no_mangle)]
unsafe extern "C" fn atltv_nsd_close(operation: *mut Operation) {
    if !operation.is_null() {
        // SAFETY: the caller gives the operation once.
        drop(unsafe { Box::from_raw(operation) });
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn an_event_has_a_nul_after_each_field() {
        assert_eq!(event(&[b"found", b"Office", b"_http._tcp.", b"local."]), b"found\0Office\0_http._tcp.\0local.\0");
    }
}
