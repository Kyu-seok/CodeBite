package db.migration;

import org.flywaydb.core.api.migration.BaseJavaMigration;
import org.flywaydb.core.api.migration.Context;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;

/**
 * Edit Request #497: a Diagram under count-task-orderings' Example 1, in
 * the English description and the Korean translation, through
 * V183.injectDiagram. The input `parent = [-1,0,0,2,2]` is a tree of tasks
 * (0 first; 1 and 2 after 0; 3 and 4 after 2) that the one-line array hides,
 * so it is drawn as a directed graph, one edge from each task's parent to it.
 * No highlight: the answer is a count of orders, not a node or path.
 */
public class V596__add_count_task_orderings_diagrams extends BaseJavaMigration {

    /** One example's Diagrams; several bodies draw several graphs, in order. */
    private record Diagram(String slug, int example, String... bodies) {}

    private static final List<Diagram> DIAGRAMS = List.of(
            new Diagram("count-task-orderings", 1,
                    "edges: [[0,1],[0,2],[2,3],[2,4]]"
                            + "\ndirected: true"));

    @Override
    public void migrate(Context ctx) throws Exception {
        for (Diagram d : DIAGRAMS) {
            StringBuilder blocks = new StringBuilder();
            for (String body : d.bodies()) {
                if (blocks.length() > 0) blocks.append("\n\n");
                blocks.append("```diagram-graph\n").append(body).append("\n```");
            }
            insertAfterExample(ctx, d.slug(), "**Example " + d.example() + ":**", blocks.toString(), false);
            insertAfterExample(ctx, d.slug(), "**예시 " + d.example() + ":**", blocks.toString(), true);
        }
    }

    private void insertAfterExample(Context ctx, String slug, String marker, String block, boolean ko)
            throws Exception {
        String selectSql = ko
                ? "SELECT pt.id, pt.description FROM problem_translations pt "
                        + "JOIN problems p ON pt.problem_id = p.id "
                        + "WHERE p.slug = ? AND pt.locale = 'ko'"
                : "SELECT id, description FROM problems WHERE slug = ?";
        String updateSql = ko
                ? "UPDATE problem_translations SET description = ? WHERE id = ?"
                : "UPDATE problems SET description = ? WHERE id = ?";

        try (PreparedStatement ps = ctx.getConnection().prepareStatement(selectSql)) {
            ps.setString(1, slug);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new IllegalStateException("No " + (ko ? "ko" : "en") + " description for " + slug);
                }
                long id = rs.getLong(1);
                String desc = rs.getString(2);
                String updated = V183__add_tree_diagrams_batch1.injectDiagram(desc, marker, block);
                if (updated.equals(desc)) {
                    throw new IllegalStateException(marker + " not found in the " + (ko ? "ko" : "en")
                            + " description of " + slug);
                }
                try (PreparedStatement ups = ctx.getConnection().prepareStatement(updateSql)) {
                    ups.setString(1, updated);
                    ups.setLong(2, id);
                    ups.executeUpdate();
                }
            }
        }
    }
}
