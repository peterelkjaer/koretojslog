package dk.peterelkjaer.koretojslog;

/** Beregninger til Android Auto-skærmens layout. Ren Java uden Android, så de kan afprøves på en computer. */
final class DashLayout {
    private DashLayout() { }

    /**
     * Hvor langt nede indholdet skal begynde (px fra fladens top).
     * Fuld skærm: 0. Den synlige flade starter ganske vist under Android Autos knap, men knappen dækker kun hjørnet.
     * Splitskærm: fladen er større end kortet, så toppen er gemt bag kortets kant. Android Auto fortæller ikke hvor meget
     * (den synlige flades top tæller også knappen med), så afstanden i bunden bruges også i toppen.
     *
     * @param widest den bredeste synlige flade, der er set på samme skærm (0 = ukendt)
     */
    static int top(int width, int height, int left, int top, int right, int bottom, int widest) {
        if (!split(width, left, right, widest)) return 0;
        int inset = Math.min(top, height - bottom);
        return Math.max(0, Math.min(inset, Math.round(height * 0.14f)));
    }

    /** Rundt speedometer (fra 2.6.0): kun i fuld skærm, og når der er bredde nok til både ringen og felterne. */
    static boolean ring(int w, int h, boolean split) { return !split && w >= h * 1.45f; }

    /** Splitskærm: kant på begge sider af den synlige flade, eller tydeligt smallere end den har været. */
    static boolean split(int width, int left, int right, int widest) {
        int min = Math.max(2, width / 100);
        return (left >= min && width - right >= min) || (right - left) < widest * 0.8f;
    }
}
