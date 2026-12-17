package dk.peterelkjaer.koretojslog;

/** Beregninger til Android Auto-skærmens layout. Ren Java uden Android, så de kan afprøves på en computer. */
final class DashLayout {
    private DashLayout() { }

    /**
     * Hvor langt nede indholdet skal begynde (px fra fladens top).
     * Går den synlige flade helt ud til siderne: 0. Den starter ganske vist under Android Autos knap, men knappen dækker kun hjørnet.
     * Er der kant i siderne (kort med afrundede hjørner, eller splitskærm), er toppen gemt bag kanten. Android Auto fortæller
     * ikke hvor meget (den synlige flades top tæller også knappen med), så afstanden i bunden bruges også i toppen.
     *
     * @param widest den bredeste synlige flade, der er set på samme skærm (0 = ukendt)
     */
    static int top(int width, int height, int left, int top, int right, int bottom, int widest) {
        if (!framed(width, left, right) && !split(width, left, right, widest)) return 0;
        int inset = Math.min(top, height - bottom);
        return Math.max(0, Math.min(inset, Math.round(height * 0.14f)));
    }

    /** Rundt speedometer (fra 2.6.0): kun i fuld skærm, og når der er bredde nok til både ringen og felterne. */
    static boolean ring(int w, int h, boolean split) { return !split && w >= h * 1.45f; }

    /** Kant på begge sider. Det sker også i fuld skærm: Carpuride 712D melder 1280×592 med synlig 16–1264. */
    static boolean framed(int width, int left, int right) {
        int min = Math.max(2, width / 100);
        return left >= min && width - right >= min;
    }

    /**
     * Splitskærm: den synlige flade er tydeligt smallere end hele fladen (eller end den har været).
     * Carpuride 712D i split: fladen er stadig 1280 bred, men kun 445–1251 er synlig.
     */
    static boolean split(int width, int left, int right, int widest) {
        return (right - left) < Math.max(width, widest) * 0.8f;
    }
}
