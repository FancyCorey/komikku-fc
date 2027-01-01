# Guide diagrams

The guides show diagrams as SVG images. The editable Mermaid source (`.mmd`) sits beside each image. The surrounding paragraphs explain the steps in text.

## Updating a diagram

1. Edit the diagram's `.mmd` file.
2. Render the matching `.svg` with Mermaid CLI and `mermaid-config.json`. For example, run this from the repository root.

   ```sh
   mmdc -i docs/kmk/diagrams/source-evaluation/automatic-check.mmd -o docs/kmk/diagrams/source-evaluation/automatic-check.svg -c docs/kmk/diagrams/mermaid-config.json -b white
   ```

3. Check the labels and arrow directions at desktop and phone widths. Keep the source and SVG together when you update the guide.

Diagrams updated for v0.9.7 use Mermaid CLI 11.16.0. Earlier diagrams used 11.4.2. Render only the diagrams you changed.

Use short labels and line breaks to keep diagrams readable at phone widths. Keep the white image background so the labels stay readable in light and dark themes.

Embed each SVG with an explicit width and descriptive alt text. Keep the diagram within its original width and aim for at most 480 pixels wide and 480 pixels tall. Link to the full image so readers can enlarge detailed labels.
