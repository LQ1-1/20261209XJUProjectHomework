package com.examtracker.rezeption;

import com.examtracker.common.directory.Names;
import com.examtracker.exam.catalog.CatalogService.*;
import com.examtracker.geography.GeographyService.*;
import org.junit.jupiter.api.Test;
import java.time.*;
import java.util.*;
import static com.examtracker.rezeption.Conditions.*;
import static com.examtracker.rezeption.IntentModel.*;
import static org.assertj.core.api.Assertions.*;

class ConditionsTest {
    final LocalDate today = LocalDate.of(2028,1,30);
    final Catalog catalog = new Catalog(List.of(),List.of(new Label(1,"IELTS",true,0)),
            List.of(new Type(1,1,2,"IELTS Academic",List.of(),true,0),
                    new Type(2,1,2,"IELTS General Training",List.of(),true,0)),List.of());
    final Filters geo = new Filters(List.of(
            new FilterCountry(1,"DE",new Names("德国","Germany",null,null)),
            new FilterCountry(2,"US",new Names("美国","USA",null,null))),
            List.of(new FilterCity(3,1,new Names(null,"Berlin",null,null),List.of("BER")),
                    new FilterCity(4,2,new Names(null,"Berlin",null,null),List.of("Btown"))),
            List.of(new FilterCenter(5,3,"Institute")));

    @Test
    void categoryAndAmbiguousCityMustBeExplicit() {
        var c = new Conditions(catalog,geo,Locale.ENGLISH,null);
        c.merge(new Intent(Action.EXAMS,"IELTS","","","Berlin","",DateKind.EXAM,"NEXT_WEEK","en"),"",today);
        assertThat(c.type).isNull();
        assertThat(c.types()).hasSize(2);
        assertThat(c.places).extracting(Option::name).containsExactly("Berlin · Germany #3","Berlin · USA #4");
        var next = new Conditions(catalog,geo,Locale.ENGLISH,new Context(c.query(),c.goal,Field.TYPE,null,c.missingPlace));
        var blank = new Intent(Action.FOLLOW,"","","","","",DateKind.KEEP,"","");
        next.merge(blank,"Either",today);
        assertThat(next.type).isNull();
        next.pending = Field.TYPE;
        next.merge(blank,"IELTS Academic",today);
        assertThat(next.type.id()).isEqualTo(1);
        assertThat(next.missingPlace).isEqualTo(Field.CITY);
        next.pending = Field.CITY;
        next.merge(blank,"Berlin · Germany #3",today);
        assertThat(next.city.id()).isEqualTo(3);
        next.merge(new Intent(Action.FOLLOW,"","","","","Institute",DateKind.KEEP,"",""),"",today);
        assertThat(next.center.id()).isEqualTo(5);
        next.merge(new Intent(Action.FOLLOW,"","","","Btown","",DateKind.KEEP,"",""),"",today);
        assertThat(next.country.id()).isEqualTo(2);
        assertThat(next.center).isNull();
        assertThat(next.query().examFrom()).isEqualTo("2028-01-31");
    }

    @Test
    void misplacedCityStillRequiresAnUnambiguousDirectoryMatch() {
        var c = new Conditions(catalog,geo,Locale.ENGLISH,null);
        c.merge(new Intent(Action.EXAMS,"IELTS","","Berlin","","",DateKind.KEEP,"",""),"Berlin",today);
        assertThat(c.missingPlace).isEqualTo(Field.CITY);
        assertThat(c.places).hasSize(2);
        c.merge(new Intent(Action.FOLLOW,"","","BER","","",DateKind.KEEP,"",""),"BER",today);
        assertThat(c.query().cityIds()).containsExactly(3L);
        assertThat(c.query().countryIds()).containsExactly(1L);
        c.merge(new Intent(Action.FOLLOW,"","","Unknown","","",DateKind.KEEP,"",""),"Unknown",today);
        assertThat(c.missingPlace).isEqualTo(Field.PLACE);
    }

    @Test
    void datesAndInvalidContext() {
        assertThat(Dates.parse("NEXT_WEEK",today).to()).isEqualTo("2028-02-06");
        assertThat(Dates.parse("NEXT_MONTH",today).to()).isEqualTo("2028-02-29");
        assertThat(Dates.parse("TODAY",today).from()).isEqualTo(today);
        assertThatThrownBy(() -> Dates.parse("2027-02-29",today)).isInstanceOf(DateTimeException.class);
        assertThatThrownBy(() -> Dates.parse("2027-02-03/2027-02-01",today)).isInstanceOf(IllegalArgumentException.class);
        var c = new Conditions(catalog,geo,Locale.ENGLISH,null);
        c.country = geo.countries().getFirst();
        c.city = geo.cities().getLast();
        var forged = new Context(c.query(),Action.EXAMS,null,null,null);
        assertThatThrownBy(() -> new Conditions(catalog,geo,Locale.ENGLISH,forged)).isInstanceOf(IllegalArgumentException.class);
    }
}
