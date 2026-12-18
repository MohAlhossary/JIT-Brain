package io.github.wicrobotics.jitbrain.emit;

/** Writes a plan as Kotlin for a MercurialFTC program. */
public final class MercurialKotlinEmitter extends SourceEmitter {
    /** @param packageName the package of the file to write */
    public MercurialKotlinEmitter(String packageName) {
        super(Dialect.KOTLIN, Target.MERCURIAL, packageName);
    }
}
