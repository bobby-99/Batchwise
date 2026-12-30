package com.batchwise;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

class BoundariesTest {
    @Test void modules() {
        var classes=new ClassFileImporter().importPackages("com.batchwise");
        for(String module:new String[]{"orders","inventory","identity","messaging"}) {
            for(String target:new String[]{"orders","inventory","messaging"}) {
                if(!module.equals(target))
                    noClasses().that().resideInAPackage(".."+module+"..")
                        .should().dependOnClassesThat().resideInAPackage(".."+target+"..").check(classes);
            }
        }
    }
}
