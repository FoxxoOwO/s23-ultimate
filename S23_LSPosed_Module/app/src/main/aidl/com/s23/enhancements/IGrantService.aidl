package com.s23.enhancements;

/** Runs privileged shell commands inside a Shizuku user service process. */
interface IGrantService {
    int exec(String command);
}
