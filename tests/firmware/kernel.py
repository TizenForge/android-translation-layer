#!/usr/bin/env python3
"""Runs a program with the system calls of Linux 4.1, the oldest kernel of a TV: kernel.py <program> [argument]...

qemu gives the calls of the program to the kernel of the PC. A later call than the last one of Linux 4.1 gives ENOSYS."""

import ctypes
import errno
import os
import platform
import struct
import sys

PR_SET_SECCOMP, PR_SET_NO_NEW_PRIVS, SECCOMP_MODE_FILTER = 22, 38, 2
LOAD, JUMP_IF_GREATER, RETURN = 0x20, 0x25, 0x06
ERRNO, ALLOW = 0x00050000, 0x7FFF0000
EXECVEAT = 322

if platform.machine() != "x86_64":
    sys.exit("the numbers of the system calls are for x86_64")
code = b"".join(
    struct.pack("<HBBI", *step)
    for step in [(LOAD, 0, 0, 0), (JUMP_IF_GREATER, 0, 1, EXECVEAT), (RETURN, 0, 0, ERRNO | errno.ENOSYS), (RETURN, 0, 0, ALLOW)]
)


class Program(ctypes.Structure):
    _fields_ = [("length", ctypes.c_ushort), ("filter", ctypes.c_char_p)]


libc = ctypes.CDLL(None, use_errno=True)
program = Program(len(code) // 8, code)
if libc.prctl(PR_SET_NO_NEW_PRIVS, 1, 0, 0, 0) or libc.prctl(PR_SET_SECCOMP, SECCOMP_MODE_FILTER, ctypes.byref(program), 0, 0):
    sys.exit("no filter for the system calls: " + os.strerror(ctypes.get_errno()))
os.execvp(sys.argv[1], sys.argv[1:])
