// Only GitHub #183, bionic ARM64. SetColorMarker's ABI mirrors PushColorMarker.
// Preserve packet boundaries. No string access, debug scope, wait, or flip.
.text
marker:
    cbz x0, invalid
    cbz x2, invalid
    tst x0, #3
    b.ne invalid
    cmp w1, #3
    b.lo invalid
    cmp w1, #4, lsl #12
    b.hi invalid
    sub w8, w1, #2
    mov w9, #0x1000
    movk w9, #0xc000, lsl #16
    orr w9, w9, w8, lsl #16
    // Untagged PM4 NOP. Remaining payload words ignored by the processor.
    str wzr, [x0, #4]
    str w9, [x0]
    mov w0, wzr
    ret
invalid:
    mov w0, #-1
    ret
registration:
    // Same 72-byte object & existing argument decoder as PushColorMarker.
    // Read only the existing local GOT. Keep SetColorMarker's NID and address.
    adrp x9, #39505920
    ldp x8, x9, [x9, #208]
    add x8, x8, #16
    add x9, x9, #16
    stp x8, xzr, [x0]
    stp xzr, x9, [x0, #16]
    movi v0.2d, #0
    stp q0, q0, [x0, #32]
    adrp x10, #39501824
    ldr x10, [x10, #2632]
    str x10, [x0, #64]
    add x9, x0, #24
    str x9, [sp, #2704]
    str x0, [sp, #2712]
