package dev.coolbot.bot.api.v2.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * Metadata for workflow context variables available in Liquid templates.
 * Used by the frontend to display available variables in the variable picker.
 */
public class WorkflowContextVariableMetadata {
    
    public static class VariableCategory {
        private String name;
        private String icon; // Icon identifier (e.g., "user", "guild", "analytics")
        private String description;
        private List<VariableDefinition> variables;
        
        public VariableCategory() {
            this.variables = new ArrayList<>();
        }
        
        public VariableCategory(String name, String icon, String description) {
            this.name = name;
            this.icon = icon;
            this.description = description;
            this.variables = new ArrayList<>();
        }
        
        public String getName() { return name; }
        public void setName(String name) { this.name = name; }
        
        public String getIcon() { return icon; }
        public void setIcon(String icon) { this.icon = icon; }
        
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
        
        public List<VariableDefinition> getVariables() { return variables; }
        public void setVariables(List<VariableDefinition> variables) { this.variables = variables; }
    }
    
    public static class VariableDefinition {
        private String label;
        private String value; // Liquid template path (e.g., "{{ user.id }}")
        private String description;
        
        public VariableDefinition() {}
        
        public VariableDefinition(String label, String value, String description) {
            this.label = label;
            this.value = value;
            this.description = description;
        }
        
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
        
        public String getValue() { return value; }
        public void setValue(String value) { this.value = value; }
        
        public String getDescription() { return description; }
        public void setDescription(String description) { this.description = description; }
    }
    
    private List<VariableCategory> categories;
    
    public WorkflowContextVariableMetadata() {
        this.categories = new ArrayList<>();
    }
    
    public List<VariableCategory> getCategories() { return categories; }
    public void setCategories(List<VariableCategory> categories) { this.categories = categories; }
}


