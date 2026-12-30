;; The runs of the tasks family; oracle/README.md describes their keys. Data, never evaluated.
(
 (:source "projects.org" :dump stuck)
 (:source "projects.org" :name "tags" :dump stuck
  :settings "projects.next_keywords = []\nprojects.next_tags = [\"next\"]")
 (:source "projects.org" :name "any-tag" :dump stuck
  :settings "projects.next_keywords = []\nprojects.next_tags = [\"*\"]")
 (:source "projects.org" :name "any-keyword" :dump stuck
  :settings "projects.next_keywords = [\"*\"]")
 (:source "projects.org" :name "text" :dump stuck
  :settings "projects.next_keywords = []\nprojects.next_text = \"#now\"")
 (:source "projects.org" :name "all-three" :dump stuck
  :settings "projects.next_keywords = [\"NEXT\"]\nprojects.next_tags = [\"home\", \"NEXT\"]\nprojects.next_text = \"now#.\"")
 (:source "projects.org" :name "nothing" :dump stuck
  :settings "projects.next_keywords = []")
 (:source "projects.org" :name "nested" :dump stuck
  :settings "projects.match = \"level:<=2 todo:active\"\nprojects.next_keywords = [\"NEXT\"]")
 (:source "projects.org" :name "by-tag" :dump stuck
  :settings "projects.match = \"tag:project\"")
 (:source "projects.org" :name "by-keyword" :dump stuck
  :settings "projects.match = \"todo:PROJECT\"")
 (:source "projects-odd.org" :dump stuck)

 (:source "dependencies.org" :dump blocked)
 (:source "dependencies.org" :name "entries" :dump blocked
  :settings "todo.enforce_dependencies = true")
 (:source "dependencies.org" :name "inherited" :dump blocked
  :settings "todo.enforce_dependencies = true\n[[property]]\nkey = \"ORDERED\"\ninherit = true\n[[property]]\nkey = \"NOBLOCKING\"\ninherit = true")
 (:source "dependencies.org" :name "hide" :dump blocked
  :settings "todo.enforce_dependencies = true\ntodo.enforce_checkbox_dependencies = true\nagenda.dim_blocked = \"hide\"")
 (:source "dependencies.org" :name "no-dimming" :dump blocked
  :settings "todo.enforce_dependencies = true\nagenda.dim_blocked = false")
 (:source "checkboxes.org" :name "entries" :dump blocked
  :settings "todo.enforce_dependencies = true")
 (:source "checkboxes.org" :name "boxes" :dump blocked
  :settings "todo.enforce_checkbox_dependencies = true")
 (:source "checkboxes.org" :name "hide" :dump blocked
  :settings "todo.enforce_checkbox_dependencies = true\nagenda.dim_blocked = \"hide\"")
 (:source "checkboxes.org" :name "both-hide" :dump blocked
  :settings "todo.enforce_dependencies = true\ntodo.enforce_checkbox_dependencies = true\nagenda.dim_blocked = \"hide\"")
)
