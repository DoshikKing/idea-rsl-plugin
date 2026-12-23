package dev.doshikking.rsl;

import java.util.ArrayList;
import java.util.List;

import static dev.doshikking.rsl.RslTokens.Kind;

public final class RslAnalysisTest {
    public static void main(String[] args) {
        lexer();
        captureOutput();
        validModules();
        diagnostics();
        System.out.println("RSL lexer and static analyzer checks passed");
    }

    private static void lexer() {
        String source = """
                VaR _счёт:MoNeY=$12.50, hex=#F2, value=.123e-2;
                /* outer /* inner */ tail */ // comment
                [ # /* raw text */ ] ({Параметр x}, "a\\"b");
                """;
        List<Kind> actual = new ArrayList<>();
        int state = 0;
        for (int offset = 0; offset < source.length(); ) {
            var match = RslTokens.scan(source, offset, source.length(), state);
            state = RslTokens.nextState(source, offset, match, state);
            assert match.end() > offset : match;
            if (match.kind() != Kind.SPACE) actual.add(match.kind());
            offset = match.end();
        }
        assert actual.equals(List.of(Kind.KEYWORD, Kind.NAME, Kind.COLON, Kind.TYPE, Kind.ASSIGN, Kind.NUMBER,
                Kind.COMMA, Kind.NAME, Kind.ASSIGN, Kind.NUMBER, Kind.COMMA, Kind.NAME, Kind.ASSIGN, Kind.NUMBER,
                Kind.SEMICOLON, Kind.BLOCK_COMMENT, Kind.LINE_COMMENT, Kind.FORM, Kind.LPAREN, Kind.SPECIAL_NAME,
                Kind.COMMA, Kind.STRING, Kind.RPAREN, Kind.SEMICOLON)) : actual;
    }

    private static void captureOutput() {
        String form = """
                [
                  SELECT CASE WHEN g.t_ErrorText ~ '^[A-Za-z]+[0-9]+'
                    THEN split_part(g.t_ErrorText, ':', 1) ELSE '' END AS ErrorCode,
                    'it''s ]', '[', values[indexes[1]]
                  FROM requests g
                ]""";
        assert RslTokens.scan(form + ";", 0, form.length() + 1, 0)
                .equals(new RslTokens.Match(Kind.FORM, form.length()));
        clean("""
                private macro getQuery()
                  CaptureOutput();
                  %s;
                  var query = StopCaptureOutput();
                  return query;
                end;
                """.formatted(form));
        String adjacent = "[don't]; [don't];";
        assert RslTokens.scan(adjacent, 0, adjacent.length(), 0).end() == "[don't]".length();
        clean("[ SELECT \"]\", ']' ]; [next];");
        String open = "[ SELECT '[0-9]', arr[1]";
        assert RslTokens.scan(open, 0, open.length(), 0).kind() == Kind.OPEN_FORM;
    }

    private static void validModules() {
        clean("result = a > 0 && b != 0 || fallback ? f(a ? b : c) : d ? -1 : 0;");
        clean("result = a ? b ? c : d : e;");
        clean("""
                supplierBillID[supplierBillID.size] = javaObj.supplierBillID.get(i);
                Ob.prop [1] = items[byKey["]"]][0];
                if (hasItems(items[0])) [ ## ] (items[0]); end;
                macro output [ Text ] end;
                macro typedOutput():integer [ Text ]; return 1 end;
                class (Base) Report() [ Text ] end;
                """);
        clean("""
                import rslx, "report.mac";
                file f(client) btr key 0 write;
                record r(client, "other") txt 8;
                array values;
                values(0)(1) = #F2;
                const LIMIT = 10;
                private class (Base) Report(title: string)
                  var label = title;
                  macro printReport(arg:@variant):integer
                    var limit = 4;
                    for (var i:integer, 1, limit)
                      if (i == 1)
                        [ Сумма #### ] (arg:r:10);
                      elif (not false)
                        continue;
                      else
                        break;
                      end
                    end;
                    while (false) break end;
                    with(this)
                      label = string(arg);
                    end;
                    limit = local(arg);
                    return i
                  onerror (err)
                    println(err.message);
                  end;
                end;
                for (item, values) println(item) end;
                for (counter,,10,) break end;
                for break end;
                break;
                onerror (err)
                  println(err.message);
                end;
                /* trailing data after END is ignored
                """);
        clean("""
                macro calc
                  var n;
                  macro nested()
                    n = 2;
                  end;
                  nested;
                  return n
                end;
                actual = calc
                """);
    }

    private static void diagnostics() {
        problem("x = a ? b;", ";", "Ожидается «:»");
        problem("x = a ? b : ;", ";", "Ожидается выражение");
        problem("x = a && ;", ";", "Ожидается выражение");
        problem("if () end;", ")", "выражение в условии");
        problem("while true\n  break\nend;", "true", "Ожидается «(» после «while»");
        problem("if (true) else elif (false) end;", "elif", "перед «else»");
        problem("if (true) else else end;", "else", "только одна ветвь");
        problem("for (index, 1, 5, 1, 9) end;", ",", "до четырёх параметров");
        problem("for (1, 2) end;", "1", "переменная цикла");
        problem("macro (a) end;", "(", "имя после «macro»");
        problem("macro run(a,) end;", ")", "имя формального параметра");
        problem("macro run(a b) end;", "b", "«,» между элементами списка параметров");
        problem("class Report()\nmacro run()\nreturn 1\nend;", "class", "не закрыт");
        problem("macro run() onerror onerror end;", "onerror", "только один обработчик");
        problem("run(1 2);", "2", "«,» между элементами списка аргументов");
        problem("run(1,);", ")", "Ожидается аргумент");
        problem("run(1];", "]", "Ожидается «)» после аргументов");
        problem("run(1));", ")", "Лишняя закрывающая скобка");
        problem("items[0 = 2;", ";", "Ожидается «]»");
        problem("items[] = 2;", "]", "Ожидается выражение");
        problem("const PRICE = 10; price = 20;", "price", "Нельзя изменить");
        problem("const RATE = 10; for (rate, 1, 2) break end;", "rate", "Нельзя изменить");
        problem("var name; macro run(name, NAME) end;", "NAME", "Повторное объявление");
        problem("var a; if(true) var A; end;", "A", "Повторное объявление");
        problem("const LIMIT:integer;", "LIMIT", "начальное значение");
        problem("1 = 2;", "=", "Слева");
        problem("if (true)\n println(1);", "if", "не закрыт");
        problem("else\n println(1);", "else", "вне подходящего блока");
        problem("while (true\nend;", "end", "Ожидается «)»");
        problem("var s = \"bad\nvar x;", "\"bad", "Незакрытая строка");
        problem("var n = $;", "$", "Неверная числовая");
        problem("var n = 1e-;", "1e-", "Неверная числовая");
        problem("var n; /* outer /* inner */", "/*", "Незакрытый комментарий");
        problem("[ ## ## ] (1);", "[ ## ## ]", "Число полей");
        problem("var n;\nvar n;", "n", "Повторное объявление");
        problem("var ", "var", "Ожидается идентификатор");
        String longName = "a".repeat(81);
        problem("var " + longName, longName, "длиннее 80");
        String deep = "if(true)\n".repeat(120) + "end;\n".repeat(120);
        assert RslAnalysis.analyze(deep).stream().anyMatch(p -> p.message().contains("вложенных блоков"));
    }

    private static void clean(String source) {
        var problems = RslAnalysis.analyze(source);
        assert problems.isEmpty() : problems;
    }

    private static void problem(String source, String text, String message) {
        var problems = RslAnalysis.analyze(source);
        assert problems.stream().anyMatch(p -> source.substring(p.start(), p.end()).equals(text)
                && p.message().contains(message)) : source + " " + problems;
    }
}
