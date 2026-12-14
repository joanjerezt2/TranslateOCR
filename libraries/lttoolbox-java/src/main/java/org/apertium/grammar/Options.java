package org.apertium.grammar;

import java.util.ArrayList;
import java.util.List;

public class Options {

    public enum ArgRequirement {
        NO_ARG, REQUIRES_ARG, OPTIONAL_ARG
    }

    public static class Option {
        public final String longName;
        public final char shortName;
        public final ArgRequirement hasArg;
        public final String description;

        public boolean doesOccur = false;
        public String value = null;

        public Option(String longName, char shortName, ArgRequirement hasArg, String description) {
            this.longName = longName;
            this.shortName = shortName;
            this.hasArg = hasArg;
            this.description = description;
        }
    }

    /**
     * Parsea los argumentos y devuelve la lista de argumentos posicionales (no opciones).
     * Lanza IllegalArgumentException si hay una opción desconocida o falta un argumento requerido.
     */
    public static List<String> parseArgs(String[] args, List<Option> options) {
        List<String> remaining = new ArrayList<>();
        boolean stopOptions = false;

        for (int i = 0; i < args.length; i++) {
            String arg = args[i];

            if (!stopOptions && arg.startsWith("-") && arg.length() > 1) {
                if (arg.equals("--")) {
                    stopOptions = true;
                } else if (arg.startsWith("--")) {
                    // Opción larga (--foo)
                    String name = arg.substring(2);
                    Option opt = options.stream()
                            .filter(o -> name.equals(o.longName))
                            .findFirst()
                            .orElseThrow(() -> new IllegalArgumentException("Opción desconocida: " + arg));

                    opt.doesOccur = true;
                    if (opt.hasArg != ArgRequirement.NO_ARG) {
                        if (i + 1 < args.length && !isOption(args[i + 1])) {
                            opt.value = args[++i];
                        } else if (opt.hasArg == ArgRequirement.REQUIRES_ARG) {
                            throw new IllegalArgumentException("Falta argumento para: " + arg);
                        }
                    }
                } else {
                    // Opciones cortas (-f o agrupadas -abc)
                    for (int j = 1; j < arg.length(); j++) {
                        char c = arg.charAt(j);
                        Option opt = options.stream()
                                .filter(o -> o.shortName == c)
                                .findFirst()
                                .orElseThrow(() -> new IllegalArgumentException("Opción desconocida: -" + c));

                        opt.doesOccur = true;
                        if (opt.hasArg != ArgRequirement.NO_ARG) {
                            if (j + 1 < arg.length()) {
                                // El resto de la cadena es el argumento (ej: -fvalor)
                                opt.value = arg.substring(j + 1);
                                break;
                            } else if (i + 1 < args.length && !isOption(args[i + 1])) {
                                // El argumento está en el siguiente elemento de args
                                opt.value = args[++i];
                                break;
                            } else if (opt.hasArg == ArgRequirement.REQUIRES_ARG) {
                                throw new IllegalArgumentException("Falta argumento para: -" + c);
                            }
                        }
                    }
                }
            } else {
                // Argumento normal (o "-" suelto, o to-do lo que va después de "--")
                remaining.add(arg);
            }
        }
        return remaining;
    }

    private static boolean isOption(String s) {
        return s.startsWith("-") && s.length() > 1;
    }

    static Option[] options;

    enum OPTIONS {
        HELP1,
        HELP2,
        VERSION,
        VERSION_TOO_OLD,
        GRAMMAR,
        GRAMMAR_OUT,
        GRAMMAR_BIN,
        GRAMMAR_ONLY,
        ORDERED,
        UNSAFE,
        SECTIONS,
        RULES,
        RULE,
        NRULES,
        NRULES_INV,
        DODEBUG,
        DEBUG_RULES,
        VERBOSE,
        QUIET,
        VISLCGCOMPAT,
        STDIN,
        STDOUT,
        STDERR,
        CODEPAGE_GLOBAL,
        CODEPAGE_GRAMMAR,
        CODEPAGE_INPUT,
        CODEPAGE_OUTPUT,
        NOMAPPINGS,
        NOCORRECTIONS,
        NOBEFORESECTIONS,
        NOSECTIONS,
        NOAFTERSECTIONS,
        TRACE,
        TRACE_NAME_ONLY,
        TRACE_NO_REMOVED,
        TRACE_ENCL,
        PIPE_DELETED,
        DRYRUN,
        SINGLERUN,
        MAXRUNS,
        PROFILING,
        MAPPING_PREFIX,
        UNICODE_TAGS,
        UNIQUE_TAGS,
        PRINT_IDS,
        PRINT_DEP,
        NUM_WINDOWS,
        ALWAYS_SPAN,
        SOFT_LIMIT,
        HARD_LIMIT,
        TEXT_DELIMIT,
        DEP_DELIMIT,
        DEP_ABSOLUTE,
        DEP_ORIGINAL,
        DEP_ALLOW_LOOPS,
        DEP_BLOCK_CROSSING,
        MAGIC_READINGS,
        NO_PASS_ORIGIN,
        SPLIT_MAPPINGS,
        SHOW_END_TAGS,
        SHOW_UNUSED_SETS,
        SHOW_TAGS,
        SHOW_TAG_HASHES,
        SHOW_SET_HASHES,
        DUMP_AST,
        NO_BREAK,
        IN_CG,
        IN_NICELINE,
        IN_APERTIUM,
        IN_FST,
        IN_PLAIN,
        IN_JSONL,
        IN_BINARY,
        OUT_CG,
        OUT_APERTIUM,
        OUT_FST,
        OUT_MATXIN,
        OUT_NICELINE,
        OUT_PLAIN,
        OUT_JSONL,
        OUT_BINARY,
        NUM_OPTIONS,
    }
}
