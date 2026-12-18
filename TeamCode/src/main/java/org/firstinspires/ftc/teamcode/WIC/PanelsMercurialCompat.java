package org.firstinspires.ftc.teamcode.WIC;

import android.content.Context;

import com.bylazar.panels.reflection.ClassFinder;

import org.firstinspires.ftc.ftccommon.external.OnCreate;

/**
 * Workaround for a Panels + Mercurial 2 incompatibility.
 *
 * At startup Panels scans the APK and calls Class.forName(name) on every class, which runs each class's
 * static initializer on Panels' own thread. Mercurial's continuation classes (Continuations, Command, ...)
 * build continuations in their static initializers, and that reads Mercurial's per-thread settings, which
 * only exist on threads where Mercurial.initialiseThread() has been called (i.e. inside a Mercurial program).
 * On Panels' thread it throws, Android marks the class as permanently failed, and every Mercurial program
 * then crashes with "NoClassDefFoundError: ...mercurial/continuations/Continuations".
 *
 * Panels skips any package in ClassFinder's ignored set. @OnCreate hooks run when the app starts, before
 * the event loop exists, and Panels only starts scanning from its event-loop hook, so adding Mercurial's
 * package here keeps Panels from initializing those classes.
 *
 * Remove this once Panels stops initializing classes during its scan, or Mercurial's static
 * initializers stop depending on thread state.
 */
public final class PanelsMercurialCompat {
    private PanelsMercurialCompat() { }

    @OnCreate
    public static void excludeMercurialFromPanelsScan(Context context) {
        ClassFinder.INSTANCE.getDEFAULT_IGNORED_PACKAGES().add("dev.frozenmilk.dairy.mercurial");
    }
}
