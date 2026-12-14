/* Full screen on the Watchy. Its PebbleOS runs our flint binary and gives a flint app a 144x168 framebuffer,
   centered on its 200x200 display. A binary can also say what display it was built for, in a PebblePlatformInfo
   right after the GNU build ID note: this one says "any black and white rectangle", so the Watchy hands us all of
   its display, and the layout follows the layer bounds. PROCESS_INFO_HAS_PLATFORM_INFO in the header points the
   firmware here (watchy_flags.h). Stock PebbleOS has no such flag and never reads the record, so real watches see
   16 bytes of unused data at the start of .text. */
#if defined(PBL_PLATFORM_FLINT)
/* The linker script puts plain .text right after the build ID; every C function here sits in a .text.* section, so
   this record comes first. Nothing calls it, so the wscript names it a garbage collection root. Fields: version 1,
   length 16, abi armv7m, rect shape, no size (flexible), no features, memory 0, 1 bit color, flags FLEXIBLE. */
__asm__(".pushsection .text\n"
        ".global oeffi_platform_info\n"
        "oeffi_platform_info:\n"
        ".byte 1, 16, 1, 0\n"
        ".short 0, 0\n"
        ".word 0\n"
        ".short 0\n"
        ".byte 1, 1\n"
        ".popsection\n");
#endif
