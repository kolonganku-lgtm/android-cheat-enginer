package com.eko.ace;
interface IMemService {
    void destroy() = 16777114;
    String regions() = 1;
    int scan(long base, int size, long value, int mode) = 2;
    long[] results(int max) = 3;
    void write(long offset, long value, int size) = 4;
    void setValues(in long[] values) = 5;
    long[] peek(long base, in long[] offsets) = 6;
}
