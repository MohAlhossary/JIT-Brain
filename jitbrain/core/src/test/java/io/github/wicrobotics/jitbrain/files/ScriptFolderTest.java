package io.github.wicrobotics.jitbrain.files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.wicrobotics.jitbrain.TestFiles;
import io.github.wicrobotics.jitbrain.util.ScriptError;

public class ScriptFolderTest {
    @Rule
    public TemporaryFolder temp = new TemporaryFolder();

    private File dir;
    private ScriptFolder folder;

    @Before
    public void setUp() {
        dir = new File(temp.getRoot(), "jitbrain");
        folder = new ScriptFolder(dir);
    }

    private static Map<String, String> files(String... namesAndContents) {
        Map<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i < namesAndContents.length; i += 2) map.put(namesAndContents[i], namesAndContents[i + 1]);
        return map;
    }

    private String read(String name) throws IOException {
        return ScriptFolder.read(new File(dir, name));
    }

    private void write(String name, String text) throws IOException {
        ScriptFolder.write(new File(dir, name), text);
    }

    @Test
    public void filesFromTheAppAreCopiedOnceAndRobotEditsAreNeverLost() throws IOException {
        assertEquals("[a.yaml: copied from the app., mapping.xml: copied from the app.]",
                folder.install(files("a.yaml", "one\n", "mapping.xml", "<x/>")).toString());
        assertEquals("one\n", read("a.yaml"));

        // the same app again: nothing happens
        assertTrue(folder.install(files("a.yaml", "one\n", "mapping.xml", "<x/>")).isEmpty());

        // the team edits the script on the robot; restarting the same app keeps the edit
        write("a.yaml", "edited on robot\n");
        assertTrue(folder.install(files("a.yaml", "one\n", "mapping.xml", "<x/>")).isEmpty());
        assertEquals("edited on robot\n", read("a.yaml"));

        // a new app brings new versions of both: the untouched file is updated, the edited one is kept
        List<String> notes = folder.install(files("a.yaml", "two\n", "mapping.xml", "<y/>"));
        assertEquals(2, notes.size());
        assertTrue(notes.get(0), notes.get(0).startsWith("a.yaml: the copy on the robot was edited, so it was kept."));
        assertEquals("mapping.xml: updated from the app.", notes.get(1));
        assertEquals("edited on robot\n", read("a.yaml"));
        assertEquals("two\n", read("a.yaml.from-app"));
        assertEquals("<y/>", read("mapping.xml"));

        // and it does not repeat that on every boot
        assertTrue(folder.install(files("a.yaml", "two\n", "mapping.xml", "<y/>")).isEmpty());

        // a deleted file comes back
        assertTrue(new File(dir, "mapping.xml").delete());
        assertEquals("[mapping.xml: copied from the app.]", folder.install(files("mapping.xml", "<y/>")).toString());
    }

    @Test
    public void windowsLineEndingsDoNotCountAsAnEdit() throws IOException {
        folder.install(files("a.yaml", "one\ntwo\n"));
        write("a.yaml", "one\r\ntwo\r\n");
        assertEquals("[a.yaml: updated from the app.]", folder.install(files("a.yaml", "three\n")).toString());
    }

    @Test
    public void drawingsBecomeScriptsAndLaterOnlyReplaceThePaths() throws IOException {
        assertTrue(dir.mkdirs());
        write("blue.pp.json", TestFiles.read("blue-sample.pp.json"));
        List<String> notes = folder.convertDrawings();
        assertEquals("blue.pp.json: made the new script blue.yaml.", notes.get(0));
        String script = read("blue.yaml");
        assertTrue(script, script.contains("path-1:"));

        // nothing changed: nothing to do, and no backup
        assertTrue(folder.convertDrawings().isEmpty());
        assertFalse(new File(dir, "blue.yaml.bak").exists());

        // the team writes steps, then redraws the path in the Visualizer
        String edited = script.substring(0, script.indexOf("\nsteps:") + 1) + "steps:\n  - follow: path-1\n  - wait: 1s   # my step\n";
        write("blue.yaml", edited);
        write("blue.pp.json", TestFiles.read("blue-sample.pp.json").replace("61.9295", "70.5"));
        notes = folder.convertDrawings();
        assertTrue(notes.toString(), notes.get(0).startsWith("blue.pp.json: the drawing changed, so the paths in blue.yaml were replaced"));
        String merged = read("blue.yaml");
        assertTrue(merged, merged.contains("70.5"));
        assertTrue(merged, merged.contains("  - wait: 1s   # my step"));
        assertEquals(edited, read("blue.yaml.bak"));

        write("broken.pp.json", "{ not json");
        notes = folder.convertDrawings();
        assertEquals(notes.toString(), 1, notes.size());
        assertTrue(notes.get(0), notes.get(0).startsWith("broken.pp.json: could not be converted."));
    }

    @Test
    public void scriptsAreListedByTheirAutoNameEvenWhenBroken() throws IOException {
        assertTrue(dir.mkdirs());
        write("b.yaml", "jitbrain: 1\nauto: Blue Near\ngroup: Blue\nthen: Cortex\n");
        write("a.yaml", "jitbrain: 1\n");
        write("c.yaml", "jitbrain: 1\nauto: Blue Near\n");
        write("d.yml", "this: [is not valid\n");
        write("mapping.xml", "<jitbrain version=\"1\"/>");
        write("notes.txt", "ignored");
        List<ScriptFolder.Entry> entries = folder.scripts();
        assertEquals(4, entries.size());
        assertEquals("a", entries.get(0).name);
        assertNull(entries.get(0).group);
        assertEquals("Blue Near", entries.get(1).name);
        assertEquals("Blue", entries.get(1).group);
        assertEquals("Cortex", entries.get(1).then);
        assertEquals("Blue Near (c)", entries.get(2).name);
        assertEquals("d", entries.get(3).name);
        assertTrue(new ScriptFolder(new File(dir, "missing")).scripts().isEmpty());
    }

    @Test
    public void aPlanIsReadAgainOnlyWhenAFileChanged() throws IOException {
        assertTrue(dir.mkdirs());
        File script = new File(dir, "example.yaml");
        write("example.yaml", TestFiles.read("example.yaml"));
        write("mapping.xml", TestFiles.read("mapping.xml"));

        ScriptFolder.Loaded first = folder.load(script);
        assertFalse(first.cached);
        assertEquals("Blue Near", first.plan.name);

        ScriptFolder.Loaded second = folder.load(script);
        assertTrue(second.cached);
        assertSame(first.plan, second.plan);

        write("example.yaml", TestFiles.read("example.yaml").replace("rpm: 2500", "rpm: 2600"));
        ScriptFolder.Loaded third = folder.load(script);
        assertFalse(third.cached);
        assertNotSame(first.plan, third.plan);
        assertEquals(2600.0, third.plan.step("spin").number("rpm"), 0);

        write("mapping.xml", TestFiles.read("mapping.xml").replace("max=\"6000\"", "max=\"2000\""));
        try {
            folder.load(script);
            fail();
        } catch (ScriptError e) {
            assertTrue(e.getMessage(), e.getMessage().contains("above the maximum 2000"));
        }
    }

    @Test
    public void aMissingMappingFileIsExplained() throws IOException {
        assertTrue(dir.mkdirs());
        write("a.yaml", "jitbrain: 1\n");
        try {
            folder.load(new File(dir, "a.yaml"));
            fail();
        } catch (ScriptError e) {
            assertTrue(e.getMessage(), e.getMessage().contains("there is no mapping.xml in"));
        }
    }
}
