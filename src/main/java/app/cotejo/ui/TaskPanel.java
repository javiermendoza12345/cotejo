package app.cotejo.ui;

import app.cotejo.core.Task;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.util.ArrayList;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.Timer;

/** Background operations with pause, cancel and log. */
final class TaskPanel extends JPanel {
    private final class Line extends JPanel {
        final Task t;
        final JLabel text = new JLabel();
        final JProgressBar bar = new JProgressBar();
        final JButton pause = new JButton("Pausar"), cancel = new JButton("Cancelar"), log = new JButton("Registro");

        Line(Task t) {
            super(new BorderLayout(8, 0));
            this.t = t;
            bar.setIndeterminate(true);
            bar.setPreferredSize(new Dimension(80, 8));
            pause.addActionListener(e -> { t.pause(t.state != Task.State.PAUSED); update(); });
            cancel.addActionListener(e -> { if (t.over()) { lines.remove(this); list.remove(this); refit(); } else t.cancel(); });
            log.addActionListener(e -> { synchronized (t.log) { Ui.info(this, t.log.isEmpty() ? "Sin entradas" : String.join("\n", t.log.subList(Math.max(0, t.log.size() - 2000), t.log.size()))); } });
            JPanel b = new JPanel(new FlowLayout(FlowLayout.RIGHT, 4, 0));
            b.add(bar);
            b.add(pause);
            b.add(log);
            b.add(cancel);
            add(text);
            add(b, BorderLayout.EAST);
            setBorder(BorderFactory.createEmptyBorder(2, 10, 2, 8));
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 34));
            update();
        }

        void update() {
            String s = switch (t.state) { case WAITING -> "En espera"; case RUNNING -> t.current; case PAUSED -> "En pausa"; case DONE -> "Terminado"; case FAILED -> "Terminado con errores"; case CANCELLED -> "Cancelado"; };
            text.setText(t.title + ":  " + s + String.format("   %,d elementos, %,d KB%s", t.items, t.bytes / 1024, t.errors > 0 ? ", " + t.errors + " errores" : ""));
            text.setForeground(t.errors > 0 ? Theme.get("textDiff") : null);
            boolean over = t.over();
            bar.setVisible(!over && t.state != Task.State.PAUSED);
            pause.setVisible(!over);
            pause.setText(t.state == Task.State.PAUSED ? "Continuar" : "Pausar");
            cancel.setText(over ? "Quitar" : "Cancelar");
        }
    }

    private final JPanel list = new JPanel();
    private final List<Line> lines = new ArrayList<>();
    private final Timer timer = new Timer(200, e -> tick());

    TaskPanel() {
        super(new BorderLayout());
        list.setLayout(new BoxLayout(list, BoxLayout.Y_AXIS));
        JScrollPane s = new JScrollPane(list);
        s.setBorder(BorderFactory.createMatteBorder(1, 0, 0, 0, Theme.get("gap")));
        add(s);
        setVisible(false);
    }

    void add(Task t) {
        // Successful old entries leave room for new ones.
        for (Line l : new ArrayList<>(lines)) if (l.t.state == Task.State.DONE) { lines.remove(l); list.remove(l); }
        Line l = new Line(t);
        lines.add(l);
        list.add(l);
        refit();
        timer.start();
        Ui.execute(t);
    }

    boolean running() { return lines.stream().anyMatch(l -> !l.t.over()); }

    private void tick() { boolean any = false; for (Line l : lines) { l.update(); any |= !l.t.over(); } if (!any) timer.stop(); }

    private void refit() { setVisible(!lines.isEmpty()); setPreferredSize(new Dimension(100, Math.min(4, lines.size()) * 36 + 4)); if (getParent() != null) getParent().revalidate(); list.revalidate(); list.repaint(); }
}
