package org.oculix.wayland.robot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.Rectangle;
import java.util.List;

import org.junit.jupiter.api.Test;

/** What KdeRobot does with kwin-input's window list and with KWin scripts, without KWin. */
class KdeRobotTest {

    private static final String FIRST = "{11111111-2222-3333-4444-555555555555}";
    private static final String SECOND = "{aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee}";

    @Test
    void theWindowListIsSplitIntoRecordsAndFields() {
        String reply = FIRST + "\t4242\t10\t20\t800\t600\tac\tkonsole\tA title"
                + "\u001e" + SECOND + "\t17\t0\t0\t300\t200\tm\tfirefox\t";
        List<String[]> records = KdeRobot.windowRecords(reply);
        assertEquals(2, records.size());
        assertEquals(FIRST, records.get(0)[0]);
        assertEquals("4242", records.get(0)[1]);
        assertEquals("ac", records.get(0)[6]);
        assertEquals("konsole", records.get(0)[7]);
        assertEquals("A title", records.get(0)[8]);
        assertEquals(SECOND, records.get(1)[0]);
        assertEquals("m", records.get(1)[6]);
        assertEquals("", records.get(1)[8]);            // a window without a title
    }

    @Test
    void anEmptyAnswerListsNoWindow() {
        assertTrue(KdeRobot.windowRecords("").isEmpty());
    }

    @Test
    void aRecordCutShortIsLeftOut() {
        assertTrue(KdeRobot.windowRecords(FIRST + "\t4242\t10").isEmpty());
    }

    @Test
    void theScreensAreReadFromTheOutputsAnswerInItsOrder() {
        // kwin-input: "name x y w h scale;..." in logical coordinates
        List<Rectangle> screens = KdeRobot.outputRectangles("Virtual-1 0 0 1920 1080 1;Virtual-2 1920 0 1280 720 1");
        assertEquals(List.of(new Rectangle(0, 0, 1920, 1080), new Rectangle(1920, 0, 1280, 720)), screens);
    }

    @Test
    void anOutputsAnswerWithoutScreenListsNone() {
        assertTrue(KdeRobot.outputRectangles("").isEmpty());
        assertTrue(KdeRobot.outputRectangles("Virtual-1 0 0").isEmpty());   // a record cut short
    }

    @Test
    void logicalBoundsBecomeX11BoundsEdgeByEdge() {
        assertEquals(new Rectangle(10, 20, 800, 600), KdeRobot.toX11(10, 20, 800, 600, 1));
        // 10 * 1.25 = 12.5 and 810 * 1.25 = 1012.5 both round up: the width stays 1000.
        assertEquals(new Rectangle(13, 25, 1000, 750), KdeRobot.toX11(10, 20, 800, 600, 1.25));
    }

    @Test
    void aWindowScriptFindsItsWindowActsAndAnswers() {
        String script = KdeRobot.windowScript(FIRST, "target.minimized = true;");
        assertTrue(script.contains("String(all[i].internalId) === '" + FIRST + "'"), script);
        assertTrue(script.contains("if (target) { target.minimized = true; }"), script);
        assertTrue(script.contains("reply(target ? 1 : 0);"), script);
    }

    @Test
    void whatIsNotAKWinIdNeverReachesAScript() {
        assertThrows(WaylandRobotException.class,
                () -> KdeRobot.windowScript("'); workspace.windowList()[0].closeWindow(); ('", "target.closeWindow();"));
    }
}
